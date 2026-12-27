import {
  Injectable,
  Logger,
} from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { JwtService } from '@nestjs/jwt';
import {
  ConnectedSocket,
  MessageBody,
  OnGatewayConnection,
  OnGatewayDisconnect,
  SubscribeMessage,
  WebSocketGateway,
  WebSocketServer,
} from '@nestjs/websockets';
import { Server, Socket } from 'socket.io';
import { PrismaService } from '../prisma/prisma.service';

interface SocketUserData {
  userId: string;
  displayName: string;
}

@Injectable()
@WebSocketGateway({
  namespace: '/ws',
  cors: {
    origin: (origin: string | undefined, cb: (err: Error | null, allow?: boolean) => void) => {
      const allowed = (process.env.CORS_ORIGINS ?? 'http://localhost:3000')
        .split(',')
        .map((o) => o.trim())
        .filter(Boolean);
      if (!origin || allowed.includes(origin)) return cb(null, true);
      return cb(null, false);
    },
    credentials: true,
  },
})
export class RealtimeGateway implements OnGatewayConnection, OnGatewayDisconnect {
  @WebSocketServer()
  server!: Server;

  private readonly logger = new Logger(RealtimeGateway.name);
  private readonly onlineSocketCounts = new Map<string, number>();

  constructor(
    private readonly jwtService: JwtService,
    private readonly configService: ConfigService,
    private readonly prisma: PrismaService,
  ) {}

  async handleConnection(client: Socket) {
    try {
      const rawToken =
        (client.handshake.auth?.token as string | undefined) ||
        (client.handshake.headers?.authorization?.replace(/^Bearer\s+/i, '') ?? '');

      if (!rawToken) {
        client.disconnect(true);
        return;
      }

      const user = await this.authenticateToken(rawToken);
      if (!user) {
        client.disconnect(true);
        return;
      }

      client.data.user = user;
      await client.join(this.userRoom(user.userId));

      // Auto-join user's conversations for instant real-time message delivery
      const memberships = await this.prisma.conversationMember.findMany({
        where: { userId: user.userId },
        select: { conversationId: true },
      });
      for (const m of memberships) {
        await client.join(this.conversationRoom(m.conversationId));
      }

      const prevCount = this.onlineSocketCounts.get(user.userId) ?? 0;
      this.onlineSocketCounts.set(user.userId, prevCount + 1);
      if (prevCount === 0) {
        for (const m of memberships) {
          client.to(this.conversationRoom(m.conversationId)).emit('user:presence', {
            userId: user.userId,
            online: true,
          });
        }
      }

      await this.prisma.user.update({
        where: { id: user.userId },
        data: { lastSeenAt: new Date() },
      });

      const unreadCount = await this.prisma.notification.count({
        where: { userId: user.userId, isRead: false },
      });

      client.emit('connection:ready', {
        userId: user.userId,
        unreadCount,
      });
    } catch (err) {
      this.logger.debug(`WS auth failed: ${(err as Error).message}`);
      client.disconnect(true);
    }
  }

  async handleDisconnect(client: Socket) {
    const user = client.data.user as SocketUserData | undefined;
    if (user?.userId) {
      const nextCount = Math.max(0, (this.onlineSocketCounts.get(user.userId) ?? 1) - 1);
      if (nextCount === 0) {
        this.onlineSocketCounts.delete(user.userId);
        const now = new Date();
        const memberships = await this.prisma.conversationMember
          .findMany({
            where: { userId: user.userId },
            select: { conversationId: true },
          })
          .catch(() => []);
        for (const m of memberships) {
          this.emitToConversation(m.conversationId, 'user:presence', {
            userId: user.userId,
            online: false,
            lastSeenAt: now.toISOString(),
          });
        }
      } else {
        this.onlineSocketCounts.set(user.userId, nextCount);
      }

      await this.prisma.user
        .update({
          where: { id: user.userId },
          data: { lastSeenAt: new Date() },
        })
        .catch(() => undefined);
    }
  }

  isUserOnline(userId: string): boolean {
    return (this.onlineSocketCounts.get(userId) ?? 0) > 0;
  }

  @SubscribeMessage('conversation:join')
  async handleJoinConversation(
    @ConnectedSocket() client: Socket,
    @MessageBody() payload: { conversationId?: string },
  ) {
    const user = client.data.user as SocketUserData | undefined;
    const conversationId = payload?.conversationId;
    if (!user || !conversationId) return { ok: false };

    const membership = await this.prisma.conversationMember.findUnique({
      where: {
        conversationId_userId: {
          conversationId,
          userId: user.userId,
        },
      },
      select: { id: true },
    });
    if (!membership) return { ok: false, error: 'Forbidden' };

    await client.join(this.conversationRoom(conversationId));
    return { ok: true };
  }

  @SubscribeMessage('conversation:typing')
  async handleTyping(
    @ConnectedSocket() client: Socket,
    @MessageBody() payload: { conversationId?: string; isTyping?: boolean },
  ) {
    const user = client.data.user as SocketUserData | undefined;
    if (!user || !payload?.conversationId) return;
    const room = this.conversationRoom(payload.conversationId);
    if (!client.rooms.has(room)) return;

    client.to(room).emit('conversation:typing', {
      conversationId: payload.conversationId,
      userId: user.userId,
      displayName: user.displayName,
      isTyping: Boolean(payload.isTyping),
    });
  }

  @SubscribeMessage('notifications:sync')
  async handleNotificationsSync(@ConnectedSocket() client: Socket) {
    const user = client.data.user as SocketUserData | undefined;
    if (!user) return { ok: false };

    const [items, unreadCount] = await Promise.all([
      this.prisma.notification.findMany({
        where: { userId: user.userId, isRead: false },
        orderBy: { createdAt: 'desc' },
        take: 50,
      }),
      this.prisma.notification.count({
        where: { userId: user.userId, isRead: false },
      }),
    ]);

    return {
      ok: true,
      unread_count: unreadCount,
      items: items.map((n) => ({
        id: n.id,
        type: n.type,
        title: n.title,
        body: n.body,
        data: n.data,
        is_read: n.isRead,
        created_at: n.createdAt.toISOString(),
      })),
    };
  }

  emitToUser(userId: string, event: string, payload: unknown) {
    this.server?.to(this.userRoom(userId)).emit(event, payload);
  }

  emitToConversation(conversationId: string, event: string, payload: unknown) {
    this.server?.to(this.conversationRoom(conversationId)).emit(event, payload);
  }

  emitToRace(raceId: string, event: string, payload: unknown) {
    this.server?.to(`race:${raceId}`).emit(event, payload);
  }

  @SubscribeMessage('race:join')
  async handleJoinRace(
    @ConnectedSocket() client: Socket,
    @MessageBody() payload: { raceId?: string },
  ) {
    const user = client.data.user as SocketUserData | undefined;
    const raceId = payload?.raceId;
    if (!user || !raceId) return { ok: false };

    const race = await this.prisma.race.findUnique({
      where: { id: raceId },
      select: { creatorId: true, opponentId: true, isPublic: true },
    });
    if (!race) return { ok: false };
    if (!race.isPublic && race.creatorId !== user.userId && race.opponentId !== user.userId) {
      return { ok: false, error: 'Forbidden' };
    }
    await client.join(`race:${raceId}`);
    return { ok: true };
  }

  private userRoom(userId: string) {
    return `user:${userId}`;
  }

  private conversationRoom(conversationId: string) {
    return `conv:${conversationId}`;
  }

  private async authenticateToken(token: string): Promise<SocketUserData | null> {
    try {
      const payload = await this.jwtService.verifyAsync<{
        sub?: string;
        type?: string;
        tv?: number;
      }>(token, {
        secret: this.configService.getOrThrow<string>('JWT_ACCESS_SECRET'),
      });
      if (payload.type === 'access' && payload.sub) {
        const dbUser = await this.prisma.user.findUnique({
          where: { id: payload.sub },
          select: { id: true, displayName: true, tokenVersion: true },
        });
        const tokenVersion = typeof payload.tv === 'number' ? payload.tv : 0;
        if (dbUser && tokenVersion === (dbUser.tokenVersion ?? 0)) {
          return { userId: dbUser.id, displayName: dbUser.displayName };
        }
      }
    } catch {
      return null;
    }

    return null;
  }
}

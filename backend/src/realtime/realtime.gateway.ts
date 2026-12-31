import { Injectable, Logger, Optional } from '@nestjs/common';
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
import {
  FriendshipStatus,
  RaceRoomStatus,
  RaceRoomVisibility,
} from '@prisma/client';
import { Server, Socket } from 'socket.io';
import { PrismaService } from '../prisma/prisma.service';
import { RedisService } from '../redis/redis.service';

interface SocketUserData {
  userId: string;
  displayName: string;
  showOnlineStatus: boolean;
  showLastSeen: boolean;
}

const PRESENCE_KEY_PREFIX = 'presence:sockets:';
const PRESENCE_TTL_SECONDS = 60 * 60 * 6;
const RECONNECT_GRACE_MS = 45_000;

@Injectable()
@WebSocketGateway({
  namespace: '/ws',
  cors: {
    origin: (
      origin: string | undefined,
      cb: (err: Error | null, allow?: boolean) => void,
    ) => {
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
export class RealtimeGateway
  implements OnGatewayConnection, OnGatewayDisconnect
{
  @WebSocketServer()
  server!: Server;

  private readonly logger = new Logger(RealtimeGateway.name);
  private readonly onlineSocketCounts = new Map<string, number>();

  constructor(
    private readonly jwtService: JwtService,
    private readonly configService: ConfigService,
    private readonly prisma: PrismaService,
    @Optional() private readonly redis?: RedisService,
  ) {}

  async handleConnection(client: Socket) {
    try {
      const rawToken =
        (client.handshake.auth?.token as string | undefined) ||
        (client.handshake.headers?.authorization?.replace(/^Bearer\s+/i, '') ??
          '');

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

      const memberships = await this.prisma.conversationMember.findMany({
        where: { userId: user.userId },
        select: { conversationId: true },
      });
      for (const m of memberships) {
        await client.join(this.conversationRoom(m.conversationId));
      }

      // Multi-device Redis-backed presence tracking
      const presenceKey = `${PRESENCE_KEY_PREFIX}${user.userId}`;
      const prevRedisCount = this.redis ? await this.redis.scard(presenceKey) : 0;
      const prevLocalCount = this.onlineSocketCounts.get(user.userId) ?? 0;
      const wasOffline = prevRedisCount === 0 && prevLocalCount === 0;

      this.onlineSocketCounts.set(user.userId, prevLocalCount + 1);
      if (this.redis) {
        await this.redis.sadd(presenceKey, client.id);
        await this.redis.expire(presenceKey, PRESENCE_TTL_SECONDS);
      }

      await this.prisma.user.update({
        where: { id: user.userId },
        data: { lastSeenAt: new Date() },
      });

      // Reconnect handling for active multiplayer race rooms
      await this.handleRaceRoomReconnect(client, user.userId);

      if (wasOffline && user.showOnlineStatus) {
        await this.broadcastPresenceToRelations(user.userId, true, memberships, null);
      }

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
    if (!user?.userId) return;

    const presenceKey = `${PRESENCE_KEY_PREFIX}${user.userId}`;
    const nextLocal = Math.max(
      0,
      (this.onlineSocketCounts.get(user.userId) ?? 1) - 1,
    );
    if (nextLocal === 0) {
      this.onlineSocketCounts.delete(user.userId);
    } else {
      this.onlineSocketCounts.set(user.userId, nextLocal);
    }

    let remainingCount = nextLocal;
    if (this.redis) {
      await this.redis.srem(presenceKey, client.id);
      remainingCount = await this.redis.scard(presenceKey);
    }

    const now = new Date();
    if (remainingCount === 0) {
      const memberships = await this.prisma.conversationMember
        .findMany({
          where: { userId: user.userId },
          select: { conversationId: true },
        })
        .catch(() => []);

      if (user.showOnlineStatus) {
        await this.broadcastPresenceToRelations(
          user.userId,
          false,
          memberships,
          user.showLastSeen ? now.toISOString() : null,
        );
      }

      // Mark active race room participations as temporarily disconnected with grace deadline
      await this.handleRaceRoomDisconnect(user.userId, now);
    }

    await this.prisma.user
      .update({
        where: { id: user.userId },
        data: { lastSeenAt: now },
      })
      .catch(() => undefined);
  }

  isUserOnline(userId: string): boolean {
    return (this.onlineSocketCounts.get(userId) ?? 0) > 0;
  }

  async isUserOnlineAsync(userId: string): Promise<boolean> {
    if ((this.onlineSocketCounts.get(userId) ?? 0) > 0) return true;
    if (this.redis) {
      const count = await this.redis.scard(`${PRESENCE_KEY_PREFIX}${userId}`);
      return count > 0;
    }
    return false;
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
    if (
      !race.isPublic &&
      race.creatorId !== user.userId &&
      race.opponentId !== user.userId
    ) {
      return { ok: false, error: 'Forbidden' };
    }
    await client.join(`race:${raceId}`);
    return { ok: true };
  }

  @SubscribeMessage('race:portal:subscribe')
  async handleSubscribePortal(@ConnectedSocket() client: Socket) {
    const user = client.data.user as SocketUserData | undefined;
    if (!user) return { ok: false };
    await client.join('race:portal');

    const blockRows = await this.prisma.userBlock.findMany({
      where: { OR: [{ blockerId: user.userId }, { blockedId: user.userId }] },
      select: { blockerId: true, blockedId: true },
    });
    const blockedIds = blockRows.map((r) =>
      r.blockerId === user.userId ? r.blockedId : r.blockerId,
    );

    const rooms = await this.prisma.raceRoom.findMany({
      where: {
        status: {
          in: [
            RaceRoomStatus.WAITING_FOR_PLAYERS,
            RaceRoomStatus.FULL,
            RaceRoomStatus.READY,
            RaceRoomStatus.COUNTDOWN,
            RaceRoomStatus.IN_PROGRESS,
          ],
        },
        visibility: RaceRoomVisibility.PUBLIC,
        inviteOnly: false,
        ...(blockedIds.length > 0 ? { creatorId: { notIn: blockedIds } } : {}),
      },
      include: {
        creator: {
          select: {
            id: true,
            displayName: true,
            username: true,
            level: true,
          },
        },
        participants: {
          where: { leftAt: null },
          select: { id: true, userId: true, isReady: true, isConnected: true },
        },
      },
      orderBy: { createdAt: 'desc' },
      take: 30,
    });

    client.emit('race:portal:snapshot', {
      rooms: rooms.map((r) => ({
        id: r.id,
        room_name: r.roomName,
        race_type: r.raceType,
        duration_minutes: r.durationMinutes,
        capacity: r.capacity,
        participant_count: r.participants.length,
        visibility: r.visibility,
        status: r.status,
        invite_code: r.inviteCode,
        creator: {
          id: r.creator.id,
          display_name: r.creator.displayName,
          username: r.creator.username,
          level: r.creator.level,
        },
        created_at: r.createdAt.toISOString(),
        expires_at: r.expiresAt.toISOString(),
      })),
    });

    return { ok: true };
  }

  @SubscribeMessage('race:portal:unsubscribe')
  async handleUnsubscribePortal(@ConnectedSocket() client: Socket) {
    await client.leave('race:portal');
    return { ok: true };
  }

  @SubscribeMessage('race:room:subscribe')
  async handleSubscribeRaceRoom(
    @ConnectedSocket() client: Socket,
    @MessageBody() payload: { roomId?: string },
  ) {
    const user = client.data.user as SocketUserData | undefined;
    const roomId = payload?.roomId;
    if (!user || !roomId) return { ok: false };

    const room = await this.prisma.raceRoom.findUnique({
      where: { id: roomId },
      include: {
        participants: { where: { userId: user.userId, leftAt: null } },
      },
    });
    if (!room) return { ok: false, error: 'Room not found' };

    const isMember = room.participants.length > 0;
    if (!isMember) {
      const block = await this.prisma.userBlock?.findFirst?.({
        where: {
          OR: [
            { blockerId: user.userId, blockedId: room.creatorId },
            { blockerId: room.creatorId, blockedId: user.userId },
          ],
        },
        select: { id: true },
      });
      if (block) return { ok: false, error: 'Forbidden' };
    }
    if (!isMember && room.visibility === RaceRoomVisibility.PRIVATE) {
      const invited = await this.prisma.raceInvitation.findFirst({
        where: { roomId, inviteeId: user.userId },
        select: { id: true },
      });
      if (!invited) return { ok: false, error: 'Forbidden' };
    } else if (!isMember && room.visibility === RaceRoomVisibility.FRIENDS_ONLY) {
      const friendship = await this.prisma.friendship.findFirst({
        where: {
          status: FriendshipStatus.ACCEPTED,
          OR: [
            { requesterId: user.userId, addresseeId: room.creatorId },
            { requesterId: room.creatorId, addresseeId: user.userId },
          ],
        },
        select: { id: true },
      });
      if (!friendship) return { ok: false, error: 'Forbidden' };
    }

    await client.join(this.raceRoomChannel(roomId));
    return { ok: true };
  }

  @SubscribeMessage('race:room:unsubscribe')
  async handleUnsubscribeRaceRoom(
    @ConnectedSocket() client: Socket,
    @MessageBody() payload: { roomId?: string },
  ) {
    if (payload?.roomId) {
      await client.leave(this.raceRoomChannel(payload.roomId));
    }
    return { ok: true };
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

  emitToPortal(event: string, payload: unknown) {
    this.server?.to('race:portal').emit(event, payload);
  }

  emitToRaceRoom(roomId: string, event: string, payload: unknown) {
    this.server?.to(this.raceRoomChannel(roomId)).emit(event, payload);
  }

  private async broadcastPresenceToRelations(
    userId: string,
    online: boolean,
    memberships: { conversationId: string }[],
    lastSeenAt: string | null,
  ) {
    const payload = { userId, online, lastSeenAt };
    for (const m of memberships) {
      this.emitToConversation(m.conversationId, 'user:presence', payload);
    }

    try {
      const friendships = await this.prisma.friendship.findMany({
        where: {
          status: FriendshipStatus.ACCEPTED,
          OR: [{ requesterId: userId }, { addresseeId: userId }],
        },
        select: { requesterId: true, addresseeId: true },
      });
      for (const f of friendships) {
        const friendId = f.requesterId === userId ? f.addresseeId : f.requesterId;
        this.emitToUser(friendId, 'user:presence', payload);
      }
    } catch {
      // Non-fatal presence broadcast failure
    }
  }

  private async handleRaceRoomDisconnect(userId: string, now: Date) {
    try {
      const activeParticipants = await this.prisma.raceRoomParticipant.findMany({
        where: {
          userId,
          leftAt: null,
          room: {
            status: {
              in: [
                RaceRoomStatus.WAITING_FOR_PLAYERS,
                RaceRoomStatus.FULL,
                RaceRoomStatus.READY,
                RaceRoomStatus.COUNTDOWN,
                RaceRoomStatus.IN_PROGRESS,
              ],
            },
          },
        },
        select: { id: true, roomId: true },
      });

      const graceDeadline = new Date(now.getTime() + RECONNECT_GRACE_MS);
      for (const p of activeParticipants) {
        await this.prisma.raceRoomParticipant.update({
          where: { id: p.id },
          data: {
            isConnected: false,
            disconnectedAt: now,
            reconnectDeadlineAt: graceDeadline,
          },
        });
        this.emitToRaceRoom(p.roomId, 'race:participant:disconnected', {
          room_id: p.roomId,
          user_id: userId,
          disconnected_at: now.toISOString(),
          reconnect_deadline_at: graceDeadline.toISOString(),
        });
      }
    } catch {
      // Non-fatal disconnect hook
    }
  }

  private async handleRaceRoomReconnect(client: Socket, userId: string) {
    try {
      const disconnected = await this.prisma.raceRoomParticipant.findMany({
        where: {
          userId,
          leftAt: null,
          room: {
            status: {
              in: [
                RaceRoomStatus.WAITING_FOR_PLAYERS,
                RaceRoomStatus.FULL,
                RaceRoomStatus.READY,
                RaceRoomStatus.COUNTDOWN,
                RaceRoomStatus.IN_PROGRESS,
              ],
            },
          },
        },
        select: { id: true, roomId: true, isConnected: true },
      });

      for (const p of disconnected) {
        await client.join(this.raceRoomChannel(p.roomId));
        if (!p.isConnected) {
          await this.prisma.raceRoomParticipant.update({
            where: { id: p.id },
            data: {
              isConnected: true,
              disconnectedAt: null,
              reconnectDeadlineAt: null,
            },
          });
          this.emitToRaceRoom(p.roomId, 'race:participant:reconnected', {
            room_id: p.roomId,
            user_id: userId,
            reconnected_at: new Date().toISOString(),
          });
        }
      }
      if (disconnected.length > 0) {
        client.emit('race:room:sync_needed', {
          room_ids: disconnected.map((p) => p.roomId),
        });
      }
    } catch {
      // Non-fatal reconnect hook
    }
  }

  private userRoom(userId: string) {
    return `user:${userId}`;
  }

  private conversationRoom(conversationId: string) {
    return `conv:${conversationId}`;
  }

  private raceRoomChannel(roomId: string) {
    return `race_room:${roomId}`;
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
          select: {
            id: true,
            displayName: true,
            tokenVersion: true,
            showOnlineStatus: true,
            showLastSeen: true,
          },
        });
        const tokenVersion = typeof payload.tv === 'number' ? payload.tv : 0;
        if (dbUser && tokenVersion === (dbUser.tokenVersion ?? 0)) {
          return {
            userId: dbUser.id,
            displayName: dbUser.displayName,
            showOnlineStatus: dbUser.showOnlineStatus ?? true,
            showLastSeen: dbUser.showLastSeen ?? true,
          };
        }
      }
    } catch {
      return null;
    }

    return null;
  }
}

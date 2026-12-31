import { ConfigService } from '@nestjs/config';
import { JwtService } from '@nestjs/jwt';
import { NotificationType } from '@prisma/client';
import { RealtimeGateway } from './realtime.gateway';

describe('RealtimeGateway (backend JWT-only)', () => {
  const jwtService = new JwtService({});
  const secret = 'test-access-secret-key-at-least-32-chars-long';
  const configService = {
    getOrThrow: (k: string) => (k === 'JWT_ACCESS_SECRET' ? secret : ''),
  } as unknown as ConfigService;

  function makeSocket(token?: string) {
    const rooms = new Set<string>();
    const emit = jest.fn();
    const disconnect = jest.fn();
    const toEmit = jest.fn();
    const join = jest.fn(async (room: string) => {
      rooms.add(room);
    });
    const to = jest.fn(() => ({ emit: toEmit }));
    return {
      handshake: {
        auth: token ? { token } : {},
        headers: {},
      },
      data: {} as Record<string, unknown>,
      rooms,
      join,
      emit,
      to,
      toEmit,
      disconnect,
    };
  }

  function makeDeps() {
    const prisma = {
      user: {
        findUnique: jest.fn(),
        update: jest.fn().mockResolvedValue({}),
      },
      conversationMember: {
        findMany: jest.fn().mockResolvedValue([{ conversationId: 'conv-1' }]),
        findUnique: jest.fn(),
      },
      notification: {
        count: jest.fn().mockResolvedValue(2),
        findMany: jest.fn().mockResolvedValue([]),
      },
      race: {
        findUnique: jest.fn(),
      },
    };
    const gateway = new RealtimeGateway(jwtService, configService, prisma as any);
    const serverEmit = jest.fn();
    (gateway as any).server = { to: jest.fn(() => ({ emit: serverEmit })) };
    return { prisma, gateway, serverEmit };
  }

  it('disconnects socket without a token or with mismatched tokenVersion', async () => {
    const { prisma, gateway } = makeDeps();

    const noToken = makeSocket();
    await gateway.handleConnection(noToken as any);
    expect(noToken.disconnect).toHaveBeenCalledWith(true);

    const staleJwt = await jwtService.signAsync(
      { sub: 'u-1', type: 'access', tv: 0 },
      { secret, expiresIn: '15m' },
    );
    prisma.user.findUnique.mockResolvedValue({
      id: 'u-1',
      displayName: 'Sara',
      tokenVersion: 1,
    });
    const staleSocket = makeSocket(staleJwt);
    await gateway.handleConnection(staleSocket as any);
    expect(staleSocket.disconnect).toHaveBeenCalledWith(true);
  });

  it('authenticates valid backend JWT, tracks multi-socket presence, and sends unreadCount', async () => {
    const { prisma, gateway, serverEmit } = makeDeps();
    const token = await jwtService.signAsync(
      { sub: 'u-1', type: 'access', tv: 3 },
      { secret, expiresIn: '15m' },
    );
    prisma.user.findUnique.mockResolvedValue({
      id: 'u-1',
      displayName: 'Sara',
      tokenVersion: 3,
    });

    const sock1 = makeSocket(token);
    const sock2 = makeSocket(token);
    await gateway.handleConnection(sock1 as any);

    expect(gateway.isUserOnline('u-1')).toBe(true);
    expect(sock1.emit).toHaveBeenCalledWith('connection:ready', {
      userId: 'u-1',
      unreadCount: 2,
    });
    // Only the first socket triggers scoped online broadcast to conversations/friends
    expect(serverEmit).toHaveBeenCalledWith('user:presence', {
      userId: 'u-1',
      online: true,
      lastSeenAt: null,
    });
    const onlineCallsAfterFirst = serverEmit.mock.calls.filter(
      (c) => c[0] === 'user:presence' && c[1]?.online === true,
    ).length;

    await gateway.handleConnection(sock2 as any);
    const onlineCallsAfterSecond = serverEmit.mock.calls.filter(
      (c) => c[0] === 'user:presence' && c[1]?.online === true,
    ).length;
    expect(onlineCallsAfterSecond).toBe(onlineCallsAfterFirst);

    // Disconnecting first socket keeps user online
    serverEmit.mockClear();
    await gateway.handleDisconnect(sock1 as any);
    expect(gateway.isUserOnline('u-1')).toBe(true);
    expect(serverEmit).not.toHaveBeenCalled();

    // Disconnecting last socket broadcasts offline presence
    await gateway.handleDisconnect(sock2 as any);
    expect(gateway.isUserOnline('u-1')).toBe(false);
    expect(serverEmit).toHaveBeenCalledWith(
      'user:presence',
      expect.objectContaining({ userId: 'u-1', online: false }),
    );
  });

  it('syncs unread notifications over Socket.IO', async () => {
    const { prisma, gateway } = makeDeps();
    const createdAt = new Date('2026-12-27T02:00:00Z');
    prisma.notification.findMany.mockResolvedValue([
      {
        id: 'n-10',
        type: NotificationType.FRIEND_INVITE,
        title: 'Friend Invite',
        body: 'Ali wants to connect',
        data: {},
        isRead: false,
        createdAt,
      },
    ]);
    prisma.notification.count.mockResolvedValue(1);

    const sock = makeSocket();
    sock.data.user = { userId: 'u-1', displayName: 'Sara' };
    const result = await gateway.handleNotificationsSync(sock as any);
    expect(result).toEqual({
      ok: true,
      unread_count: 1,
      items: [
        {
          id: 'n-10',
          type: NotificationType.FRIEND_INVITE,
          title: 'Friend Invite',
          body: 'Ali wants to connect',
          data: {},
          is_read: false,
          created_at: createdAt.toISOString(),
        },
      ],
    });
  });

  it('rejects race:room:subscribe for blocked non-member users', async () => {
    const { prisma, gateway } = makeDeps();
    (prisma as any).raceRoom = {
      findUnique: jest.fn().mockResolvedValue({
        id: 'room-blocked',
        creatorId: 'creator-1',
        visibility: 'PUBLIC',
        participants: [],
      }),
    };
    (prisma as any).userBlock = {
      findFirst: jest.fn().mockResolvedValue({ id: 'block-1' }),
    };

    const sock = makeSocket();
    sock.data.user = { userId: 'blocked-user', displayName: 'Blocked' };
    const res = await gateway.handleSubscribeRaceRoom(sock as any, {
      roomId: 'room-blocked',
    });
    expect(res).toEqual({ ok: false, error: 'Forbidden' });
    expect(sock.join).not.toHaveBeenCalled();
  });
});


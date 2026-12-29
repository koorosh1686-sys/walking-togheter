import {
  BadRequestException,
  ConflictException,
  ForbiddenException,
} from '@nestjs/common';
import {
  AntiCheatRiskLevel,
  RaceInvitationStatus,
  RaceParticipantRole,
  RaceRoomStatus,
  RaceRoomVisibility,
  RaceType,
} from '@prisma/client';
import { AntiCheatService } from '../anti-cheat/anti-cheat.service';
import { NotificationsService } from '../notifications/notifications.service';
import { PrismaService } from '../prisma/prisma.service';
import { RaceRoomsService } from './race-rooms.service';

describe('RaceRoomsService', () => {
  const antiCheat = new AntiCheatService();
  const notifications = {
    createNotification: jest.fn().mockResolvedValue(undefined),
  } as unknown as NotificationsService;

  const makeUser = (id: string, name: string) => ({
    id,
    displayName: name,
    username: name.toLowerCase(),
    level: 2,
    showOnlineStatus: true,
  });

  const makeRoom = (overrides: Record<string, unknown> = {}) => ({
    id: 'room-1',
    roomName: 'Morning Sprint',
    creatorId: 'u1',
    raceType: RaceType.sprint,
    durationMinutes: 10,
    capacity: 2,
    inviteCode: 'ABC123',
    visibility: RaceRoomVisibility.PUBLIC,
    inviteOnly: false,
    status: RaceRoomStatus.WAITING_FOR_PLAYERS,
    countdownSeconds: 5,
    countdownEndsAt: null,
    startedAt: null,
    endedAt: null,
    expiresAt: new Date(Date.now() + 60_000),
    createdAt: new Date(),
    updatedAt: new Date(),
    creator: makeUser('u1', 'Ali'),
    participants: [
      {
        id: 'p1',
        roomId: 'room-1',
        userId: 'u1',
        role: RaceParticipantRole.CREATOR,
        isReady: false,
        connected: true,
        joinedAt: new Date(),
        leftAt: null,
        distanceMeters: 0,
        validatedDistanceMeters: 0,
        avgSpeedKmh: 0,
        trackingQuality: 100,
        isConnected: true,
        steps: 0,
        calories: 0,
        suspicionScore: 0,
        riskLevel: AntiCheatRiskLevel.NORMAL,
        disqualified: false,
        user: makeUser('u1', 'Ali'),
      },
    ],
    invitations: [],
    ...overrides,
  });

  it('rejects joining a room that is already at capacity (2/2, 3/3, 4/4)', async () => {
    const fullRoom = makeRoom({
      capacity: 2,
      status: RaceRoomStatus.FULL,
      participants: [
        {
          id: 'p1',
          userId: 'u1',
          role: RaceParticipantRole.CREATOR,
          leftAt: null,
          user: makeUser('u1', 'Ali'),
        },
        {
          id: 'p2',
          userId: 'u2',
          role: RaceParticipantRole.PARTICIPANT,
          leftAt: null,
          user: makeUser('u2', 'Sara'),
        },
      ],
    });
    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      raceRoom: {
        findUnique: jest.fn().mockResolvedValue(fullRoom),
      },
      userBlock: {
        findFirst: jest.fn().mockResolvedValue(null),
      },
    };
    const prisma = {
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    await expect(service.joinRoom('u3', 'room-1')).rejects.toBeInstanceOf(ConflictException);
  });

  it('rejects unauthorized access to private invite-only rooms without invitation', async () => {
    const privateRoom = makeRoom({
      visibility: RaceRoomVisibility.PRIVATE,
      inviteOnly: true,
      invitations: [],
    });
    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      raceRoom: {
        findUnique: jest.fn().mockResolvedValue(privateRoom),
      },
      userBlock: {
        findFirst: jest.fn().mockResolvedValue(null),
      },
      raceInvitation: {
        findFirst: jest.fn().mockResolvedValue(null),
      },
    };
    const prisma = {
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    await expect(service.joinRoom('stranger', 'room-1')).rejects.toBeInstanceOf(ForbiddenException);
  });

  it('enforces 2 to 4 player capacity when creating a room', async () => {
    const prisma = {
      raceRoom: { findUnique: jest.fn().mockResolvedValue(null), create: jest.fn() },
    } as unknown as PrismaService;
    const service = new RaceRoomsService(prisma, antiCheat, notifications);

    await expect(
      service.createRoom('u1', {
        room_name: 'Solo Invalid',
        race_type: RaceType.sprint,
        duration_minutes: 10,
        capacity: 1,
      }),
    ).rejects.toBeInstanceOf(BadRequestException);

    await expect(
      service.createRoom('u1', {
        room_name: 'Too Big',
        race_type: RaceType.sprint,
        duration_minutes: 10,
        capacity: 5,
      }),
    ).rejects.toBeInstanceOf(BadRequestException);
  });

  it('creates a valid 3-player room with creator joined as HOST', async () => {
    const created = makeRoom({ capacity: 3, visibility: RaceRoomVisibility.PUBLIC });
    const raceRoomMock = {
      findUnique: jest.fn().mockResolvedValue(null),
      create: jest.fn().mockResolvedValue(created),
    };
    const prisma = {
      raceRoom: raceRoomMock,
      $transaction: jest.fn((fn: (t: { raceRoom: typeof raceRoomMock }) => unknown) =>
        fn({ raceRoom: raceRoomMock }),
      ),
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    const res = await service.createRoom('u1', {
      room_name: 'Morning Sprint',
      race_type: RaceType.sprint,
      duration_minutes: 10,
      capacity: 3,
      visibility: RaceRoomVisibility.PUBLIC,
    });

    expect(res.capacity).toBe(3);
    expect(res.participants[0].role).toBe(RaceParticipantRole.CREATOR);
    expect(prisma.raceRoom.create).toHaveBeenCalledTimes(1);
  });

  it('allows joining a private room when a valid pending invitation exists', async () => {
    const privateRoom = makeRoom({
      visibility: RaceRoomVisibility.PRIVATE,
      inviteOnly: true,
      capacity: 3,
    });
    const updatedRoom = makeRoom({
      visibility: RaceRoomVisibility.PRIVATE,
      inviteOnly: true,
      capacity: 3,
      participants: [
        ...privateRoom.participants,
        {
          id: 'p2',
          roomId: 'room-1',
          userId: 'u2',
          role: RaceParticipantRole.PARTICIPANT,
          isReady: false,
          connected: true,
          joinedAt: new Date(),
          leftAt: null,
          distanceMeters: 0,
          validatedDistanceMeters: 0,
          avgSpeedKmh: 0,
          trackingQuality: 100,
          isConnected: true,
          steps: 0,
          calories: 0,
          suspicionScore: 0,
          riskLevel: AntiCheatRiskLevel.NORMAL,
          disqualified: false,
          user: makeUser('u2', 'Sara'),
        },
      ],
    });
    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      raceRoom: {
        findUnique: jest
          .fn()
          .mockResolvedValueOnce(privateRoom)
          .mockResolvedValueOnce(updatedRoom),
        update: jest.fn().mockResolvedValue(updatedRoom),
      },
      userBlock: { findFirst: jest.fn().mockResolvedValue(null) },
      raceInvitation: {
        findFirst: jest.fn().mockResolvedValue({
          id: 'inv-1',
          status: RaceInvitationStatus.PENDING,
        }),
        update: jest.fn().mockResolvedValue({ id: 'inv-1', status: RaceInvitationStatus.ACCEPTED }),
        updateMany: jest.fn().mockResolvedValue({ count: 1 }),
      },
      raceRoomParticipant: {
        upsert: jest.fn().mockResolvedValue({ id: 'p2' }),
      },
    };
    const prisma = {
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    const res = await service.joinRoom('u2', 'room-1', { fromInviteId: 'inv-1' });
    expect(res.participant_count).toBe(2);
    expect(tx.raceRoomParticipant.upsert).toHaveBeenCalledTimes(1);
  });

  it('invalidates leaderboards Redis cache after finalizing a completed room', async () => {
    const activeRoom = makeRoom({
      status: RaceRoomStatus.IN_PROGRESS,
      startedAt: new Date(Date.now() - 60_000),
      statsApplied: false,
    });
    const completedRoom = makeRoom({
      status: RaceRoomStatus.COMPLETED,
      winnerId: 'u1',
      statsApplied: true,
    });
    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      raceRoom: {
        findUnique: jest.fn().mockResolvedValue(activeRoom),
        update: jest.fn().mockResolvedValue(completedRoom),
      },
      raceRoomParticipant: {
        update: jest.fn().mockResolvedValue({}),
      },
      raceResult: {
        upsert: jest.fn().mockResolvedValue({}),
      },
      user: {
        findUnique: jest.fn().mockResolvedValue({
          id: 'u1',
          totalDistanceMeters: 1000,
          totalCalories: 50,
          racesCompleted: 1,
          totalWins: 0,
        }),
        update: jest.fn().mockResolvedValue({}),
      },
    };
    const prisma = {
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
      raceResult: { findMany: jest.fn().mockResolvedValue([]) },
    } as unknown as PrismaService;
    const redis = {
      deleteByPrefix: jest.fn().mockResolvedValue(undefined),
    };

    const service = new RaceRoomsService(
      prisma,
      antiCheat,
      notifications,
      undefined,
      redis as any,
    );
    await service.finalizeRoom('room-1');

    expect(redis.deleteByPrefix).toHaveBeenCalledWith('leaderboards:');
  });

  it('creates a persistent GROUP conversation linked via conversation_id when creating a room', async () => {
    const convCreate = jest.fn().mockResolvedValue({ id: 'conv-1' });
    const created = makeRoom({ capacity: 3, conversationId: 'conv-1' });
    const tx = {
      conversation: { create: convCreate },
      raceRoom: {
        findUnique: jest.fn().mockResolvedValue(null),
        create: jest.fn().mockResolvedValue(created),
      },
    };
    const prisma = {
      raceRoom: { findUnique: jest.fn().mockResolvedValue(null) },
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    const res = await service.createRoom('u1', {
      room_name: 'Morning Sprint',
      race_type: RaceType.sprint,
      duration_minutes: 10,
      capacity: 3,
      visibility: RaceRoomVisibility.PUBLIC,
    });

    expect(convCreate).toHaveBeenCalledTimes(1);
    expect(tx.raceRoom.create).toHaveBeenCalledWith(
      expect.objectContaining({
        data: expect.objectContaining({ conversationId: 'conv-1' }),
      }),
    );
    expect(res.conversation_id).toBe('conv-1');
  });

  it('adds joining participant to the portal GROUP conversationMember table', async () => {
    const room = makeRoom({ capacity: 3, conversationId: 'conv-1' });
    const updatedRoom = makeRoom({
      capacity: 3,
      conversationId: 'conv-1',
      participants: [
        ...room.participants,
        {
          ...room.participants[0],
          id: 'p2',
          userId: 'u2',
          role: RaceParticipantRole.PARTICIPANT,
          user: makeUser('u2', 'Sara'),
        },
      ],
    });
    const memberUpsert = jest.fn().mockResolvedValue({});
    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      raceRoom: {
        findUnique: jest.fn().mockResolvedValueOnce(room).mockResolvedValueOnce(updatedRoom),
        update: jest.fn().mockResolvedValue(updatedRoom),
      },
      userBlock: { findFirst: jest.fn().mockResolvedValue(null) },
      raceInvitation: { updateMany: jest.fn().mockResolvedValue({ count: 0 }) },
      raceRoomParticipant: { upsert: jest.fn().mockResolvedValue({ id: 'p2' }) },
      conversationMember: { upsert: memberUpsert },
    };
    const prisma = {
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    const res = await service.joinRoom('u2', 'room-1');

    expect(res.participant_count).toBe(2);
    expect(memberUpsert).toHaveBeenCalledTimes(1);
  });

  it('transitions setReady to READY (not COUNTDOWN) when all players are ready', async () => {
    const p1 = { ...makeRoom().participants[0], isReady: true };
    const p2 = {
      ...makeRoom().participants[0],
      id: 'p2',
      userId: 'u2',
      role: RaceParticipantRole.PARTICIPANT,
      isReady: false,
      user: makeUser('u2', 'Sara'),
    };
    const room = makeRoom({
      capacity: 2,
      status: RaceRoomStatus.FULL,
      participants: [p1, p2],
    });
    const refreshedParticipants = [p1, { ...p2, isReady: true }];
    const updatedRoom = makeRoom({
      capacity: 2,
      status: RaceRoomStatus.READY,
      participants: refreshedParticipants,
    });
    const raceRoomUpdate = jest.fn().mockResolvedValue(updatedRoom);
    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      raceRoom: {
        findUnique: jest.fn().mockResolvedValueOnce(room).mockResolvedValueOnce(updatedRoom),
        update: raceRoomUpdate,
      },
      raceRoomParticipant: {
        update: jest.fn().mockResolvedValue({ ...p2, isReady: true }),
        findMany: jest.fn().mockResolvedValue(refreshedParticipants),
      },
    };
    const prisma = {
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    const res = await service.setReady('u2', 'room-1', true);

    expect(res.status).toBe(RaceRoomStatus.READY);
    expect(raceRoomUpdate).toHaveBeenCalledWith(
      expect.objectContaining({
        data: expect.objectContaining({ status: RaceRoomStatus.READY, countdownStartedAt: null }),
      }),
    );
  });

  it('rejects startCountdownEarly from non-host or when any participant is not ready', async () => {
    const unreadyRoom = makeRoom({
      capacity: 2,
      status: RaceRoomStatus.FULL,
      participants: [
        { ...makeRoom().participants[0], isReady: true },
        {
          ...makeRoom().participants[0],
          id: 'p2',
          userId: 'u2',
          role: RaceParticipantRole.PARTICIPANT,
          isReady: false,
          user: makeUser('u2', 'Sara'),
        },
      ],
    });
    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      raceRoom: { findUnique: jest.fn().mockResolvedValue(unreadyRoom) },
    };
    const prisma = {
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    await expect(service.startCountdownEarly('u2', 'room-1')).rejects.toBeInstanceOf(
      ForbiddenException,
    );
    await expect(service.startCountdownEarly('u1', 'room-1')).rejects.toBeInstanceOf(
      ConflictException,
    );
  });

  it('emits race:countdown and race:room:updated to room AND every participant personal channel on host start', async () => {
    const readyParticipants = [
      { ...makeRoom().participants[0], isReady: true },
      {
        ...makeRoom().participants[0],
        id: 'p2',
        userId: 'u2',
        role: RaceParticipantRole.PARTICIPANT,
        isReady: true,
        user: makeUser('u2', 'Sara'),
      },
      {
        ...makeRoom().participants[0],
        id: 'p3',
        userId: 'u3',
        role: RaceParticipantRole.PARTICIPANT,
        isReady: true,
        user: makeUser('u3', 'Reza'),
      },
    ];
    const readyRoom = makeRoom({
      capacity: 3,
      status: RaceRoomStatus.READY,
      participants: readyParticipants,
    });
    const countdownRoom = makeRoom({
      capacity: 3,
      status: RaceRoomStatus.COUNTDOWN,
      countdownStartedAt: new Date(),
      participants: readyParticipants,
    });
    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      raceRoom: {
        findUnique: jest.fn().mockResolvedValueOnce(readyRoom).mockResolvedValueOnce(countdownRoom),
        update: jest.fn().mockResolvedValue(countdownRoom),
      },
    };
    const prisma = {
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    } as unknown as PrismaService;
    const emitToRoom = jest.fn();
    const emitToUser = jest.fn();
    const realtime = {
      emitToRaceRoom: emitToRoom,
      emitToUser,
      emitToPortal: jest.fn(),
      isUserOnline: jest.fn().mockReturnValue(true),
    };

    const service = new RaceRoomsService(prisma, antiCheat, notifications, realtime as any);
    const res = await service.startCountdownEarly('u1', 'room-1');

    expect(res.status).toBe(RaceRoomStatus.COUNTDOWN);
    expect(emitToRoom).toHaveBeenCalledWith('room-1', 'race:countdown', expect.any(Object));
    expect(emitToUser).toHaveBeenCalledWith('u1', 'race:countdown', expect.any(Object));
    expect(emitToUser).toHaveBeenCalledWith('u2', 'race:countdown', expect.any(Object));
    expect(emitToUser).toHaveBeenCalledWith('u3', 'race:countdown', expect.any(Object));
  });

  it('transitions COUNTDOWN to IN_PROGRESS on lifecycle tick and emits race:started to room and all participants', async () => {
    const countdownStartedAt = new Date(Date.now() - 10_000);
    const participants = [
      { ...makeRoom().participants[0], isReady: true },
      {
        ...makeRoom().participants[0],
        id: 'p2',
        userId: 'u2',
        role: RaceParticipantRole.PARTICIPANT,
        isReady: true,
        user: makeUser('u2', 'Sara'),
      },
    ];
    const countdownRoom = makeRoom({
      status: RaceRoomStatus.COUNTDOWN,
      countdownSeconds: 5,
      countdownStartedAt,
      participants,
    });
    const startedRoom = makeRoom({
      status: RaceRoomStatus.IN_PROGRESS,
      startedAt: new Date(),
      endedAt: new Date(Date.now() + 600_000),
      participants,
    });
    const prisma = {
      raceRoom: {
        findMany: jest
          .fn()
          .mockResolvedValueOnce([countdownRoom]) // countingDown
          .mockResolvedValueOnce([]) // elapsed
          .mockResolvedValueOnce([]), // stale waiting
        updateMany: jest.fn().mockResolvedValue({ count: 1 }),
        findUnique: jest.fn().mockResolvedValue(startedRoom),
      },
      raceInvitation: {
        updateMany: jest.fn().mockResolvedValue({ count: 0 }),
      },
    } as unknown as PrismaService;
    const emitToRaceRoom = jest.fn();
    const emitToUser = jest.fn();
    const realtime = {
      emitToRaceRoom,
      emitToUser,
      emitToPortal: jest.fn(),
      isUserOnline: jest.fn().mockReturnValue(true),
    };

    const service = new RaceRoomsService(prisma, antiCheat, notifications, realtime as any);
    const summary = await service.processLifecycleTick();

    expect(summary.startedCount).toBe(1);
    expect(emitToRaceRoom).toHaveBeenCalledWith('room-1', 'race:started', expect.any(Object));
    expect(emitToUser).toHaveBeenCalledWith('u1', 'race:started', expect.any(Object));
    expect(emitToUser).toHaveBeenCalledWith('u2', 'race:started', expect.any(Object));
  });

  it('records actual endedAt <= now when finalizing a race early', async () => {
    const futureEndedAt = new Date(Date.now() + 600_000);
    const activeRoom = makeRoom({
      status: RaceRoomStatus.IN_PROGRESS,
      startedAt: new Date(Date.now() - 60_000),
      endedAt: futureEndedAt,
      statsApplied: false,
    });
    const raceRoomUpdate = jest.fn().mockImplementation(async ({ data }) => ({
      ...activeRoom,
      ...data,
    }));
    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      raceRoom: {
        findUnique: jest.fn().mockResolvedValue(activeRoom),
        update: raceRoomUpdate,
      },
      raceRoomParticipant: { update: jest.fn().mockResolvedValue({}) },
      raceResult: { upsert: jest.fn().mockResolvedValue({}) },
      user: {
        findUnique: jest.fn().mockResolvedValue({
          id: 'u1',
          totalDistanceMeters: 0,
          totalCalories: 0,
          racesCompleted: 0,
          totalWins: 0,
        }),
        update: jest.fn().mockResolvedValue({}),
      },
    };
    const prisma = {
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
      raceResult: { findMany: jest.fn().mockResolvedValue([]) },
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    await service.finalizeRoom('room-1');

    const passedEndedAt = raceRoomUpdate.mock.calls[0][0].data.endedAt as Date;
    expect(passedEndedAt.getTime()).toBeLessThan(futureEndedAt.getTime());
  });

  it('rejects non-participants from ensureRoomConversation and lazily creates one for legacy rooms', async () => {
    const legacyRoom = makeRoom({ conversationId: null });
    const convCreate = jest.fn().mockResolvedValue({ id: 'conv-legacy' });
    const roomUpdate = jest.fn().mockResolvedValue({ ...legacyRoom, conversationId: 'conv-legacy' });
    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      raceRoom: {
        findUnique: jest.fn().mockResolvedValue(legacyRoom),
        update: roomUpdate,
      },
      conversation: { create: convCreate },
    };
    const prisma = {
      raceRoom: { findUnique: jest.fn().mockResolvedValue(legacyRoom) },
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    await expect(service.ensureRoomConversation('outsider', 'room-1')).rejects.toBeInstanceOf(
      ForbiddenException,
    );

    const chat = await service.ensureRoomConversation('u1', 'room-1');
    expect(chat.conversation_id).toBe('conv-legacy');
    expect(convCreate).toHaveBeenCalledTimes(1);
    expect(roomUpdate).toHaveBeenCalledWith(
      expect.objectContaining({ data: { conversationId: 'conv-legacy' } }),
    );
  });

  it('returns active COUNTDOWN/IN_PROGRESS room from getActiveRoomForUser', async () => {
    const activeRoom = makeRoom({ status: RaceRoomStatus.IN_PROGRESS });
    const prisma = {
      raceRoom: { findFirst: jest.fn().mockResolvedValue(activeRoom) },
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    const res = await service.getActiveRoomForUser('u1');

    expect(res?.id).toBe('room-1');
    expect(res?.status).toBe(RaceRoomStatus.IN_PROGRESS);
  });

  it('sets immutable startedAt = countdownStartedAt + 5s and endedAt = startedAt + 24h for Endurance rooms', async () => {
    const readyParticipants = [
      { ...makeRoom().participants[0], isReady: true },
      {
        ...makeRoom().participants[0],
        id: 'p2',
        userId: 'u2',
        role: RaceParticipantRole.PARTICIPANT,
        isReady: true,
        user: makeUser('u2', 'Sara'),
      },
    ];
    const enduranceRoom = makeRoom({
      raceType: RaceType.endurance,
      durationMinutes: 1440,
      capacity: 2,
      status: RaceRoomStatus.READY,
      participants: readyParticipants,
    });
    let capturedData: Record<string, any> | undefined;
    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      raceRoom: {
        findUnique: jest.fn().mockImplementation(async () => {
          if (!capturedData) return enduranceRoom;
          return { ...enduranceRoom, ...capturedData };
        }),
        update: jest.fn().mockImplementation(async ({ data }) => {
          capturedData = data;
          return { ...enduranceRoom, ...data };
        }),
      },
    };
    const prisma = {
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    const res = await service.startCountdownEarly('u1', 'room-1');

    expect(res.status).toBe(RaceRoomStatus.COUNTDOWN);
    expect(capturedData?.countdownSeconds).toBe(5);
    const countdownMs = (capturedData?.countdownStartedAt as Date).getTime();
    const startedMs = (capturedData?.startedAt as Date).getTime();
    const endedMs = (capturedData?.endedAt as Date).getTime();
    expect(startedMs - countdownMs).toBe(5_000);
    expect(endedMs - startedMs).toBe(1440 * 60 * 1000);
    expect(res.started_at).toBe(new Date(startedMs).toISOString());
    expect(res.ended_at).toBe(new Date(endedMs).toISOString());
  });

  it('rejects duplicate startCountdownEarly when room is already in COUNTDOWN or IN_PROGRESS', async () => {
    const participants = [
      { ...makeRoom().participants[0], isReady: true },
      {
        ...makeRoom().participants[0],
        id: 'p2',
        userId: 'u2',
        role: RaceParticipantRole.PARTICIPANT,
        isReady: true,
        user: makeUser('u2', 'Sara'),
      },
    ];
    for (const status of [RaceRoomStatus.COUNTDOWN, RaceRoomStatus.IN_PROGRESS]) {
      const room = makeRoom({ status, participants });
      const tx = {
        $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
        raceRoom: { findUnique: jest.fn().mockResolvedValue(room) },
      };
      const prisma = {
        $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
      } as unknown as PrismaService;
      const service = new RaceRoomsService(prisma, antiCheat, notifications);
      await expect(service.startCountdownEarly('u1', 'room-1')).rejects.toBeInstanceOf(
        ConflictException,
      );
    }
  });

  it('preserves original immutable startedAt and endedAt when lifecycle tick runs late', async () => {
    const originalStart = new Date(Date.now() - 2_500);
    const originalEnd = new Date(originalStart.getTime() + 10 * 60_000);
    const countdownRoom = makeRoom({
      status: RaceRoomStatus.COUNTDOWN,
      countdownSeconds: 5,
      countdownStartedAt: new Date(originalStart.getTime() - 5_000),
      startedAt: originalStart,
      endedAt: originalEnd,
    });
    const updateMany = jest.fn().mockResolvedValue({ count: 1 });
    const prisma = {
      raceRoom: {
        findMany: jest
          .fn()
          .mockResolvedValueOnce([countdownRoom])
          .mockResolvedValueOnce([])
          .mockResolvedValueOnce([]),
        updateMany,
        findUnique: jest.fn().mockResolvedValue({
          ...countdownRoom,
          status: RaceRoomStatus.IN_PROGRESS,
        }),
      },
      raceInvitation: { updateMany: jest.fn().mockResolvedValue({ count: 0 }) },
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    const summary = await service.processLifecycleTick();

    expect(summary.startedCount).toBe(1);
    expect(updateMany).toHaveBeenCalledWith(
      expect.objectContaining({
        data: {
          status: RaceRoomStatus.IN_PROGRESS,
          startedAt: originalStart,
          endedAt: originalEnd,
        },
      }),
    );
  });

  it('allows host to cancel cleanly during COUNTDOWN and clears countdown/start/end timestamps', async () => {
    const countdownRoom = makeRoom({
      status: RaceRoomStatus.COUNTDOWN,
      countdownStartedAt: new Date(),
      startedAt: new Date(Date.now() + 5_000),
      endedAt: new Date(Date.now() + 605_000),
    });
    const roomUpdate = jest.fn().mockResolvedValue({
      ...countdownRoom,
      status: RaceRoomStatus.CANCELLED,
      countdownStartedAt: null,
      startedAt: null,
      endedAt: null,
    });
    const tx = {
      raceInvitation: { updateMany: jest.fn().mockResolvedValue({ count: 0 }) },
      raceRoom: { update: roomUpdate },
    };
    const prisma = {
      raceRoom: { findUnique: jest.fn().mockResolvedValue(countdownRoom) },
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    } as unknown as PrismaService;
    const emitToRaceRoom = jest.fn();
    const emitToUser = jest.fn();
    const realtime = {
      emitToRaceRoom,
      emitToUser,
      emitToPortal: jest.fn(),
      isUserOnline: jest.fn().mockReturnValue(true),
    };

    const service = new RaceRoomsService(prisma, antiCheat, notifications, realtime as any);
    const res = await service.cancelRoom('u1', 'room-1');

    expect(res.status).toBe(RaceRoomStatus.CANCELLED);
    expect(roomUpdate).toHaveBeenCalledWith(
      expect.objectContaining({
        data: expect.objectContaining({
          status: RaceRoomStatus.CANCELLED,
          countdownStartedAt: null,
          startedAt: null,
          endedAt: null,
        }),
      }),
    );
    expect(emitToRaceRoom).toHaveBeenCalledWith('room-1', 'race:cancelled', expect.any(Object));
    expect(emitToUser).toHaveBeenCalledWith('u1', 'race:cancelled', expect.any(Object));
  });

  it('handles duplicate retries idempotently and rejects pre-start/post-end telemetry samples', async () => {
    const startMs = Date.now() - 30_000;
    const endMs = startMs + 600_000;
    const activeRoom = makeRoom({
      status: RaceRoomStatus.IN_PROGRESS,
      startedAt: new Date(startMs),
      endedAt: new Date(endMs),
      participants: [
        { ...makeRoom().participants[0], lastSequence: 2 },
      ],
    });
    const prisma = {
      raceRoom: { findUnique: jest.fn().mockResolvedValue(activeRoom) },
      raceProgressPoint: {
        findFirst: jest.fn().mockResolvedValue(null),
        create: jest.fn().mockResolvedValue({}),
        findMany: jest.fn().mockResolvedValue([]),
      },
      raceRoomParticipant: { update: jest.fn().mockResolvedValue({}) },
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    const res = await service.submitSamples('u1', 'room-1', [
      {
        sequence: 2,
        client_sample_id: 'dup-id',
        recorded_at: new Date(startMs + 5_000).toISOString(),
        latitude: 35.6892,
        longitude: 51.389,
        accuracy: 8,
        distance_meters: 10,
        steps: 12,
        calories: 1,
        speed_kmh: 5,
        acceleration_magnitude: 10,
      },
      {
        sequence: 3,
        client_sample_id: 'early-id',
        recorded_at: new Date(startMs - 10_000).toISOString(),
        latitude: 35.6892,
        longitude: 51.389,
        accuracy: 8,
        distance_meters: 10,
        steps: 12,
        calories: 1,
        speed_kmh: 5,
        acceleration_magnitude: 10,
      },
      {
        sequence: 4,
        client_sample_id: 'late-id',
        recorded_at: new Date(endMs + 30_000).toISOString(),
        latitude: 35.6892,
        longitude: 51.389,
        accuracy: 8,
        distance_meters: 10,
        steps: 12,
        calories: 1,
        speed_kmh: 5,
        acceleration_magnitude: 10,
      },
    ]);

    expect(res.accepted_count).toBe(0);
    expect(res.already_processed_count).toBe(1);
    expect(res.rejected_reasons?.duplicate_sequence).toBe(1);
    expect(res.rejected_reasons?.before_race_start).toBe(1);
    expect(res.rejected_reasons?.after_race_end).toBe(1);
    expect(res.server_time).toBeTruthy();
  });

  it('clamps durationSeconds to endedAt - startedAt when finalizing an overdue 24h Endurance room', async () => {
    const startedAt = new Date(Date.now() - 86_400_000 - 120_000); // 24h + 2m ago
    const endedAt = new Date(startedAt.getTime() + 86_400_000); // exact 24h deadline
    const overdueRoom = makeRoom({
      raceType: RaceType.endurance,
      durationMinutes: 1440,
      status: RaceRoomStatus.IN_PROGRESS,
      startedAt,
      endedAt,
      statsApplied: false,
    });
    const resultUpsert = jest.fn().mockResolvedValue({});
    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      raceRoom: {
        findUnique: jest.fn().mockResolvedValue(overdueRoom),
        update: jest.fn().mockImplementation(async ({ data }) => ({ ...overdueRoom, ...data })),
      },
      raceRoomParticipant: { update: jest.fn().mockResolvedValue({}) },
      raceResult: { upsert: resultUpsert },
      user: {
        findUnique: jest.fn().mockResolvedValue({
          id: 'u1',
          totalDistanceMeters: 0,
          totalCalories: 0,
          racesCompleted: 0,
          totalWins: 0,
        }),
        update: jest.fn().mockResolvedValue({}),
      },
    };
    const prisma = {
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
      raceResult: { findMany: jest.fn().mockResolvedValue([]) },
    } as unknown as PrismaService;

    const service = new RaceRoomsService(prisma, antiCheat, notifications);
    await service.finalizeRoom('room-1');

    expect(resultUpsert.mock.calls[0][0].create.durationSeconds).toBe(86_400);
  });
});

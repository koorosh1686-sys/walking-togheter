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
    const prisma = {
      raceRoom: {
        findUnique: jest.fn().mockResolvedValue(null),
        create: jest.fn().mockResolvedValue(created),
      },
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
});

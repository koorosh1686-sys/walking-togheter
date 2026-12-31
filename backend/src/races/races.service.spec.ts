import { BadRequestException, ConflictException, ForbiddenException } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { AntiCheatDecision, Prisma, RaceStatus, RaceType } from '@prisma/client';
import { AntiCheatService } from '../anti-cheat/anti-cheat.service';
import { calculateLevel } from '../common/utils/level.util';
import { RacesService } from './races.service';

describe('RacesService & Leveling', () => {
  it('computes level using floor(total_distance_km / 10) + 1', () => {
    expect(calculateLevel(0)).toBe(1);
    expect(calculateLevel(9_999)).toBe(1);
    expect(calculateLevel(10_000)).toBe(2);
    expect(calculateLevel(25_400)).toBe(3);
    expect(calculateLevel(128_700)).toBe(13);
  });

  function buildService() {
    const prismaMock: {
      race: {
        findFirst: jest.Mock;
        findUnique: jest.Mock;
        findMany: jest.Mock;
        create: jest.Mock;
        update: jest.Mock;
        updateMany: jest.Mock;
      };
      user: {
        findUnique: jest.Mock;
        update: jest.Mock;
      };
      raceProgressPoint: {
        findMany: jest.Mock;
      };
      $transaction: jest.Mock;
    } = {
      race: {
        findFirst: jest.fn(),
        findUnique: jest.fn(),
        findMany: jest.fn(),
        create: jest.fn(),
        update: jest.fn(),
        updateMany: jest.fn(),
      },
      user: {
        findUnique: jest.fn(),
        update: jest.fn(),
      },
      raceProgressPoint: {
        findMany: jest.fn(),
      },
      $transaction: jest.fn(),
    };
    prismaMock.$transaction.mockImplementation(
      (fn: (tx: typeof prismaMock) => Promise<unknown>) => fn(prismaMock),
    );

    const redisMock = {
      acquireLock: jest.fn().mockResolvedValue(true),
      releaseLock: jest.fn().mockResolvedValue(undefined),
      deleteByPrefix: jest.fn().mockResolvedValue(undefined),
      publish: jest.fn().mockResolvedValue(undefined),
      getJson: jest.fn().mockResolvedValue(null),
      setJson: jest.fn().mockResolvedValue(undefined),
    };

    const configMock = {
      get: jest.fn((key: string) =>
        key === 'RAW_POINT_RETENTION_DAYS' ? 14 : undefined,
      ),
    } as unknown as ConfigService;

    const usersMock = {
      formatPublicUser: jest.fn((u: { id: string; displayName: string }) => ({
        id: u.id,
        display_name: u.displayName,
      })),
    };

    const friendsMock = {
      getFriendIds: jest.fn().mockResolvedValue([]),
      isBlockedBetween: jest.fn().mockResolvedValue(false),
    };

    const service = new RacesService(
      prismaMock as never,
      redisMock as never,
      configMock,
      new AntiCheatService(),
      usersMock as never,
      friendsMock as never,
    );

    return { service, prismaMock, redisMock, friendsMock };
  }

  it('rejects invalid sprint durations', async () => {
    const { service } = buildService();
    await expect(
      service.createRace(
        { id: 'u1', isGuest: false },
        { type: RaceType.sprint, duration_minutes: 12 },
      ),
    ).rejects.toThrow(BadRequestException);
  });

  it('blocks guest users from creating ranked Sprint or Endurance races', async () => {
    const { service } = buildService();
    await expect(
      service.createRace(
        { id: 'guest1', isGuest: true },
        { type: RaceType.endurance },
      ),
    ).rejects.toThrow(ForbiddenException);
  });

  it('prevents a user from starting a second active solo race', async () => {
    const { service, prismaMock } = buildService();
    prismaMock.race.findFirst.mockResolvedValue({
      id: 'existing-active-race',
      type: RaceType.solo,
    });

    await expect(
      service.createRace(
        { id: 'u1', isGuest: false },
        { type: RaceType.solo },
      ),
    ).rejects.toThrow(ConflictException);
  });

  it('does not credit user stats when a race result is invalidated', async () => {
    const { service, prismaMock } = buildService();
    const now = new Date();
    const mockRace = {
      id: 'race-1',
      creatorId: 'u1',
      opponentId: null,
      type: RaceType.sprint,
      durationMinutes: 10,
      status: RaceStatus.active,
      isPublic: false,
      startTime: now,
      endTime: new Date(now.getTime() + 600_000),
      creatorReady: true,
      opponentReady: false,
      creatorSubmitted: true,
      opponentSubmitted: false,
      creatorDistanceMeters: 1500,
      opponentDistanceMeters: 0,
      creatorSteps: 2000,
      opponentSteps: 0,
      creatorCalories: 100,
      opponentCalories: 0,
      winnerId: null,
      creatorSuspicionScore: 0,
      opponentSuspicionScore: 0,
      creatorClientSuspicionScore: 0,
      opponentClientSuspicionScore: null,
      creatorAntiCheatDecision: null,
      opponentAntiCheatDecision: null,
      creatorSuspicionEvents: [],
      opponentSuspicionEvents: [],
      statsApplied: false,
      inviteCode: null,
      createdAt: now,
      updatedAt: now,
      creator: { id: 'u1', displayName: 'Cheater' },
      opponent: null,
    };

    prismaMock.race.findUnique.mockResolvedValue(mockRace);
    prismaMock.raceProgressPoint.findMany.mockResolvedValue([
      {
        recordedAt: now,
        latitude: 35.6892,
        longitude: 51.389,
        accuracy: 10,
        distanceMeters: 1500,
        steps: 2000,
        calories: 100,
        speedKmh: 9,
        accelerationMagnitude: 11,
        accelerometerFreqHz: 2.1,
        mockLocation: true,
        provider: 'gps',
      },
    ]);
    prismaMock.race.update.mockImplementation(
      async ({ data }: { data: Record<string, unknown> }) => ({
        ...mockRace,
        ...data,
      }),
    );

    const out = await service.finalizeRace('race-1');
    expect(out.race.status).toBe(RaceStatus.invalidated);
    expect(out.race.creator_anti_cheat_decision).toBe(AntiCheatDecision.INVALIDATED);
    expect(prismaMock.user.update).not.toHaveBeenCalled();
  });

  it('returns only public active races when getLiveRaces is called without auth', async () => {
    const { service, prismaMock, friendsMock, redisMock } = buildService();
    const now = new Date();
    prismaMock.race.findMany.mockResolvedValue([
      {
        id: 'pub-race-1',
        type: RaceType.sprint,
        durationMinutes: 10,
        startTime: now,
        endTime: new Date(now.getTime() + 600_000),
        creatorId: 'u1',
        creatorDistanceMeters: 850,
        creatorSteps: 1100,
        creatorCalories: 55,
        creator: { id: 'u1', displayName: 'Ali' },
        opponent: { id: 'u2', displayName: 'Sara' },
        opponentDistanceMeters: 720,
        opponentSteps: 940,
        opponentCalories: 46,
      },
    ]);

    const result = await service.getLiveRaces(undefined);

    expect(friendsMock.getFriendIds).not.toHaveBeenCalled();
    expect(prismaMock.race.findMany).toHaveBeenCalledWith(
      expect.objectContaining({
        where: { status: RaceStatus.active, isPublic: true },
      }),
    );
    expect(redisMock.setJson).toHaveBeenCalledWith('live-races:public', result, 10);
    expect(result).toHaveLength(1);
    expect(result[0]).toMatchObject({
      id: 'pub-race-1',
      type: RaceType.sprint,
      participants: [
        expect.objectContaining({ display_name: 'Ali', distance_meters: 850 }),
        expect.objectContaining({ display_name: 'Sara', distance_meters: 720 }),
      ],
    });
  });

  it('rejects inviting a blocked user when creating a race', async () => {
    const { service, prismaMock, friendsMock } = buildService();
    prismaMock.user.findUnique.mockResolvedValue({ id: 'u2', isGuest: false });
    friendsMock.isBlockedBetween.mockResolvedValue(true);

    await expect(
      service.createRace(
        { id: 'u1', isGuest: false },
        { type: RaceType.sprint, duration_minutes: 10, opponent_id: 'u2' },
      ),
    ).rejects.toThrow(ForbiddenException);
  });

  it('rejects accepting an open race slot when another player claims it first', async () => {
    const { service, prismaMock } = buildService();
    const now = new Date();
    prismaMock.race.findUnique.mockResolvedValue({
      id: 'race-open',
      creatorId: 'u1',
      opponentId: null,
      type: RaceType.sprint,
      status: RaceStatus.waiting,
      creator: { id: 'u1', displayName: 'Ali' },
      opponent: null,
      createdAt: now,
      updatedAt: now,
    });
    prismaMock.race.updateMany.mockResolvedValue({ count: 0 });

    await expect(service.acceptInvitation('u2', 'race-open')).rejects.toThrow(
      ConflictException,
    );
  });

  it('handles concurrent duplicate client_race_key gracefully via P2002 fallback', async () => {
    const { service, prismaMock } = buildService();
    const now = new Date();
    const existingRace = {
      id: 'race-dup',
      clientRaceKey: 'sync-key-1',
      creatorId: 'u1',
      opponentId: null,
      type: RaceType.solo,
      durationMinutes: 10,
      status: RaceStatus.finished,
      isPublic: false,
      startTime: now,
      endTime: now,
      creatorReady: true,
      opponentReady: false,
      creatorSubmitted: true,
      opponentSubmitted: false,
      creatorDistanceMeters: 1000,
      opponentDistanceMeters: 0,
      creatorSteps: 1350,
      opponentSteps: 0,
      creatorCalories: 70,
      opponentCalories: 0,
      winnerId: null,
      creatorSuspicionScore: 0,
      opponentSuspicionScore: 0,
      creatorClientSuspicionScore: 0,
      opponentClientSuspicionScore: null,
      creatorAntiCheatDecision: AntiCheatDecision.VALID,
      opponentAntiCheatDecision: null,
      creatorSuspicionEvents: [],
      opponentSuspicionEvents: [],
      statsApplied: true,
      inviteCode: null,
      createdAt: now,
      updatedAt: now,
      creator: { id: 'u1', displayName: 'Ali' },
      opponent: null,
    };

    prismaMock.race.findUnique
      .mockResolvedValueOnce(null)
      .mockResolvedValueOnce(existingRace);
    prismaMock.$transaction.mockRejectedValueOnce(
      new Prisma.PrismaClientKnownRequestError('Unique constraint', {
        code: 'P2002',
        clientVersion: '5.22.0',
      }),
    );

    const out = await service.syncCompletedRace('u1', {
      client_race_key: 'sync-key-1',
      type: RaceType.solo,
      duration_minutes: 10,
      distance_meters: 1000,
      steps: 1350,
      calories: 70,
      elapsed_seconds: 600,
      completed_at_ms: now.getTime(),
    });

    expect(out.id).toBe('race-dup');
  });

  it('rejects syncCompletedRace with completed_at_ms far in the future', async () => {
    const { service } = buildService();
    const futureMs = Date.now() + 10 * 60_000; // 10 min in future (> 2 min tolerance)

    await expect(
      service.syncCompletedRace('u1', {
        client_race_key: 'future-key-1',
        type: RaceType.solo,
        duration_minutes: 10,
        distance_meters: 1000,
        steps: 1350,
        calories: 70,
        elapsed_seconds: 600,
        completed_at_ms: futureMs,
      }),
    ).rejects.toThrow(BadRequestException);
  });
});


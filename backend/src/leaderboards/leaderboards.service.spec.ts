import {
  AntiCheatDecision,
  AntiCheatRiskLevel,
  RaceRoomStatus,
  RaceStatus,
} from '@prisma/client';
import { LeaderboardPeriod } from './dto/leaderboards.dto';
import { LeaderboardsService } from './leaderboards.service';

const NOW_ISO = '2026-12-28T12:00:00.000Z';
const NOW_MS = Date.parse(NOW_ISO);
const DAY_MS = 24 * 60 * 60 * 1000;

function makeLegacyRace(overrides: Record<string, unknown> = {}) {
  return {
    id: 'legacy-1',
    status: RaceStatus.finished,
    statsApplied: true,
    endTime: new Date(NOW_MS - 2 * DAY_MS),
    winnerId: 'u1',
    creatorId: 'u1',
    creatorDistanceMeters: 5000,
    creatorAntiCheatDecision: AntiCheatDecision.VALID,
    creator: { id: 'u1', displayName: 'Ali', isGuest: false },
    opponentId: 'u2',
    opponentDistanceMeters: 3000,
    opponentAntiCheatDecision: AntiCheatDecision.VALID,
    opponent: { id: 'u2', displayName: 'Sara', isGuest: false },
    ...overrides,
  };
}

function makeMultiplayerResult(overrides: Record<string, unknown> = {}) {
  return {
    id: 'mr-1',
    roomId: 'room-1',
    userId: 'u1',
    distanceMeters: 6000,
    antiCheatRiskLevel: AntiCheatRiskLevel.NORMAL,
    disqualified: false,
    countedTowardStats: true,
    completedAt: new Date(NOW_MS - 1 * DAY_MS),
    user: { id: 'u1', displayName: 'Ali', isGuest: false },
    room: {
      id: 'room-1',
      status: RaceRoomStatus.COMPLETED,
      statsApplied: true,
      winnerId: 'u1',
    },
    ...overrides,
  };
}

describe('LeaderboardsService', () => {
  let prismaMock: {
    user: { findMany: jest.Mock; count: jest.Mock };
    race: { findMany: jest.Mock };
    raceResult: { findMany: jest.Mock };
  };
  let redisMock: { getJson: jest.Mock; setJson: jest.Mock };
  let service: LeaderboardsService;

  beforeEach(() => {
    jest.useFakeTimers();
    jest.setSystemTime(new Date(NOW_ISO));

    prismaMock = {
      user: {
        findMany: jest.fn().mockResolvedValue([]),
        count: jest.fn().mockResolvedValue(0),
      },
      race: {
        findMany: jest.fn().mockResolvedValue([]),
      },
      raceResult: {
        findMany: jest.fn().mockResolvedValue([]),
      },
    };
    redisMock = {
      getJson: jest.fn().mockResolvedValue(null),
      setJson: jest.fn().mockResolvedValue(undefined),
    };
    service = new LeaderboardsService(prismaMock as never, redisMock as never);
  });

  afterEach(() => {
    jest.useRealTimers();
  });

  it('includes eligible legacy races in weekly leaderboard', async () => {
    prismaMock.race.findMany.mockResolvedValue([makeLegacyRace()]);

    const res = await service.getLeaderboard('distance', {
      period: LeaderboardPeriod.WEEKLY,
      page: 1,
      limit: 20,
    });

    expect(res.items).toEqual([
      {
        rank: 1,
        user_id: 'u1',
        display_name: 'Ali',
        total_distance_meters: 5000,
        total_distance_km: 5,
        total_wins: 1,
        level: 1,
      },
      {
        rank: 2,
        user_id: 'u2',
        display_name: 'Sara',
        total_distance_meters: 3000,
        total_distance_km: 3,
        total_wins: 0,
        level: 1,
      },
    ]);
    expect(res.meta.total).toBe(2);
  });

  it('includes eligible completed multiplayer RaceResult records (NORMAL and SUSPICIOUS)', async () => {
    prismaMock.raceResult.findMany.mockResolvedValue([
      makeMultiplayerResult({
        id: 'mr-1',
        roomId: 'room-1',
        userId: 'u1',
        distanceMeters: 7500,
        antiCheatRiskLevel: AntiCheatRiskLevel.NORMAL,
        user: { id: 'u1', displayName: 'Ali', isGuest: false },
        room: {
          id: 'room-1',
          status: RaceRoomStatus.COMPLETED,
          statsApplied: true,
          winnerId: 'u1',
        },
      }),
      makeMultiplayerResult({
        id: 'mr-2',
        roomId: 'room-1',
        userId: 'u2',
        distanceMeters: 5200,
        antiCheatRiskLevel: AntiCheatRiskLevel.SUSPICIOUS,
        user: { id: 'u2', displayName: 'Sara', isGuest: false },
        room: {
          id: 'room-1',
          status: RaceRoomStatus.COMPLETED,
          statsApplied: true,
          winnerId: 'u1',
        },
      }),
    ]);

    const res = await service.getLeaderboard('distance', {
      period: LeaderboardPeriod.WEEKLY,
      page: 1,
      limit: 20,
    });

    expect(res.items).toEqual([
      {
        rank: 1,
        user_id: 'u1',
        display_name: 'Ali',
        total_distance_meters: 7500,
        total_distance_km: 7.5,
        total_wins: 1,
        level: 1,
      },
      {
        rank: 2,
        user_id: 'u2',
        display_name: 'Sara',
        total_distance_meters: 5200,
        total_distance_km: 5.2,
        total_wins: 0,
        level: 1,
      },
    ]);
  });

  it('combines mixed legacy and multiplayer race history and computes period level from combined total', async () => {
    prismaMock.race.findMany.mockResolvedValue([
      makeLegacyRace({
        id: 'legacy-mix',
        creatorId: 'u1',
        creatorDistanceMeters: 5500,
        opponentId: 'u2',
        opponentDistanceMeters: 2000,
        winnerId: 'u1',
      }),
    ]);
    prismaMock.raceResult.findMany.mockResolvedValue([
      makeMultiplayerResult({
        id: 'mr-mix-1',
        roomId: 'room-mix',
        userId: 'u1',
        distanceMeters: 6500, // combined 12,000m -> level 2
        user: { id: 'u1', displayName: 'Ali', isGuest: false },
        room: {
          id: 'room-mix',
          status: RaceRoomStatus.COMPLETED,
          statsApplied: true,
          winnerId: 'u2',
        },
      }),
      makeMultiplayerResult({
        id: 'mr-mix-2',
        roomId: 'room-mix',
        userId: 'u2',
        distanceMeters: 7000, // combined 9,000m -> level 1
        user: { id: 'u2', displayName: 'Sara', isGuest: false },
        room: {
          id: 'room-mix',
          status: RaceRoomStatus.COMPLETED,
          statsApplied: true,
          winnerId: 'u2',
        },
      }),
    ]);

    const res = await service.getLeaderboard('distance', {
      period: LeaderboardPeriod.MONTHLY,
      page: 1,
      limit: 20,
    });

    expect(res.items).toEqual([
      {
        rank: 1,
        user_id: 'u1',
        display_name: 'Ali',
        total_distance_meters: 12000,
        total_distance_km: 12,
        total_wins: 1,
        level: 2,
      },
      {
        rank: 2,
        user_id: 'u2',
        display_name: 'Sara',
        total_distance_meters: 9000,
        total_distance_km: 9,
        total_wins: 1,
        level: 1,
      },
    ]);
  });

  it('prevents double-counting duplicate legacy and multiplayer result records', async () => {
    const legacy = makeLegacyRace({
      id: 'dup-legacy',
      opponent: null,
      opponentId: null,
      opponentDistanceMeters: 0,
      opponentAntiCheatDecision: null,
      creatorDistanceMeters: 4000,
    });
    const mp = makeMultiplayerResult({
      id: 'dup-mr-a',
      roomId: 'dup-room',
      userId: 'u1',
      distanceMeters: 3000,
    });

    prismaMock.race.findMany.mockResolvedValue([legacy, legacy]);
    prismaMock.raceResult.findMany.mockResolvedValue([
      mp,
      { ...mp, id: 'dup-mr-b' },
    ]);

    const res = await service.getLeaderboard('distance', {
      period: LeaderboardPeriod.WEEKLY,
      page: 1,
      limit: 20,
    });

    expect(res.items).toHaveLength(1);
    expect(res.items[0]).toMatchObject({
      user_id: 'u1',
      total_distance_meters: 7000,
      total_wins: 2,
    });
  });

  it('excludes disqualified, rejected, under-review, incomplete, cancelled, unconfirmed, and guest results', async () => {
    prismaMock.race.findMany.mockResolvedValue([
      makeLegacyRace({
        id: 'leg-invalidated',
        creatorAntiCheatDecision: AntiCheatDecision.INVALIDATED,
        opponentAntiCheatDecision: AntiCheatDecision.NEEDS_REVIEW,
      }),
      makeLegacyRace({
        id: 'leg-null-decision',
        creatorAntiCheatDecision: null,
        opponent: null,
        opponentId: null,
      }),
      makeLegacyRace({
        id: 'leg-cancelled',
        status: RaceStatus.cancelled,
      }),
      makeLegacyRace({
        id: 'leg-unapplied',
        statsApplied: false,
      }),
      makeLegacyRace({
        id: 'leg-guest',
        creator: { id: 'g1', displayName: 'Guest', isGuest: true },
        creatorId: 'g1',
        opponent: null,
        opponentId: null,
      }),
      makeLegacyRace({
        id: 'leg-valid',
        creatorId: 'u-good',
        creator: { id: 'u-good', displayName: 'Good', isGuest: false },
        creatorDistanceMeters: 1500,
        winnerId: 'u-good',
        opponent: null,
        opponentId: null,
      }),
    ]);

    prismaMock.raceResult.findMany.mockResolvedValue([
      makeMultiplayerResult({
        id: 'mr-dq',
        roomId: 'r-dq',
        userId: 'u-bad-1',
        disqualified: true,
        user: { id: 'u-bad-1', displayName: 'Bad1', isGuest: false },
      }),
      makeMultiplayerResult({
        id: 'mr-not-counted',
        roomId: 'r-nc',
        userId: 'u-bad-2',
        countedTowardStats: false,
        user: { id: 'u-bad-2', displayName: 'Bad2', isGuest: false },
      }),
      makeMultiplayerResult({
        id: 'mr-under-review',
        roomId: 'r-ur',
        userId: 'u-bad-3',
        antiCheatRiskLevel: AntiCheatRiskLevel.UNDER_REVIEW,
        user: { id: 'u-bad-3', displayName: 'Bad3', isGuest: false },
      }),
      makeMultiplayerResult({
        id: 'mr-dq-level',
        roomId: 'r-dql',
        userId: 'u-bad-4',
        antiCheatRiskLevel: AntiCheatRiskLevel.DISQUALIFIED,
        user: { id: 'u-bad-4', displayName: 'Bad4', isGuest: false },
      }),
      makeMultiplayerResult({
        id: 'mr-in-progress',
        roomId: 'r-ip',
        userId: 'u-bad-5',
        room: {
          id: 'r-ip',
          status: RaceRoomStatus.IN_PROGRESS,
          statsApplied: true,
          winnerId: 'u-bad-5',
        },
        user: { id: 'u-bad-5', displayName: 'Bad5', isGuest: false },
      }),
      makeMultiplayerResult({
        id: 'mr-cancelled',
        roomId: 'r-can',
        userId: 'u-bad-6',
        room: {
          id: 'r-can',
          status: RaceRoomStatus.CANCELLED,
          statsApplied: true,
          winnerId: null,
        },
        user: { id: 'u-bad-6', displayName: 'Bad6', isGuest: false },
      }),
      makeMultiplayerResult({
        id: 'mr-unconfirmed',
        roomId: 'r-unc',
        userId: 'u-bad-7',
        room: {
          id: 'r-unc',
          status: RaceRoomStatus.COMPLETED,
          statsApplied: false,
          winnerId: 'u-bad-7',
        },
        user: { id: 'u-bad-7', displayName: 'Bad7', isGuest: false },
      }),
      makeMultiplayerResult({
        id: 'mr-guest',
        roomId: 'r-gst',
        userId: 'g2',
        user: { id: 'g2', displayName: 'Guest2', isGuest: true },
      }),
    ]);

    const res = await service.getLeaderboard('distance', {
      period: LeaderboardPeriod.WEEKLY,
      page: 1,
      limit: 20,
    });

    expect(res.items).toHaveLength(1);
    expect(res.items[0].user_id).toBe('u-good');
    expect(res.items[0].total_distance_meters).toBe(1500);

    // Ensure Prisma query clauses themselves strictly filter invalid states
    expect(prismaMock.race.findMany).toHaveBeenCalledWith(
      expect.objectContaining({
        where: expect.objectContaining({
          status: RaceStatus.finished,
          statsApplied: true,
        }),
      }),
    );
    expect(prismaMock.raceResult.findMany).toHaveBeenCalledWith(
      expect.objectContaining({
        where: expect.objectContaining({
          countedTowardStats: true,
          disqualified: false,
          antiCheatRiskLevel: {
            in: [AntiCheatRiskLevel.NORMAL, AntiCheatRiskLevel.SUSPICIOUS],
          },
          room: {
            status: RaceRoomStatus.COMPLETED,
            statsApplied: true,
          },
        }),
      }),
    );
  });

  it('applies identical UTC [since, until] date boundaries for legacy and multiplayer records', async () => {
    const weeklySince = new Date(NOW_MS - 7 * DAY_MS);
    const weeklyUntil = new Date(NOW_MS);

    prismaMock.race.findMany.mockResolvedValue([
      makeLegacyRace({
        id: 'leg-exact-start',
        endTime: weeklySince,
        creatorId: 'u-start',
        creator: { id: 'u-start', displayName: 'Start', isGuest: false },
        creatorDistanceMeters: 1000,
        winnerId: null,
        opponent: null,
        opponentId: null,
      }),
      makeLegacyRace({
        id: 'leg-too-old',
        endTime: new Date(weeklySince.getTime() - 1),
        creatorId: 'u-old',
        creator: { id: 'u-old', displayName: 'Old', isGuest: false },
        creatorDistanceMeters: 9000,
        opponent: null,
        opponentId: null,
      }),
      makeLegacyRace({
        id: 'leg-future',
        endTime: new Date(weeklyUntil.getTime() + 1),
        creatorId: 'u-future',
        creator: { id: 'u-future', displayName: 'Future', isGuest: false },
        creatorDistanceMeters: 9000,
        opponent: null,
        opponentId: null,
      }),
    ]);

    prismaMock.raceResult.findMany.mockResolvedValue([
      makeMultiplayerResult({
        id: 'mr-exact-end',
        roomId: 'r-end',
        completedAt: weeklyUntil,
        userId: 'u-end',
        user: { id: 'u-end', displayName: 'End', isGuest: false },
        distanceMeters: 2000,
        room: {
          id: 'r-end',
          status: RaceRoomStatus.COMPLETED,
          statsApplied: true,
          winnerId: 'u-end',
        },
      }),
      makeMultiplayerResult({
        id: 'mr-8-days-old',
        roomId: 'r-8d',
        completedAt: new Date(NOW_MS - 8 * DAY_MS),
        userId: 'u-8d',
        user: { id: 'u-8d', displayName: 'EightDays', isGuest: false },
        distanceMeters: 5000,
        room: {
          id: 'r-8d',
          status: RaceRoomStatus.COMPLETED,
          statsApplied: true,
          winnerId: 'u-8d',
        },
      }),
    ]);

    const weekly = await service.getLeaderboard('distance', {
      period: LeaderboardPeriod.WEEKLY,
      page: 1,
      limit: 20,
    });

    expect(weekly.items.map((i) => i.user_id)).toEqual(['u-end', 'u-start']);
    expect(prismaMock.race.findMany).toHaveBeenCalledWith(
      expect.objectContaining({
        where: expect.objectContaining({
          endTime: { gte: weeklySince, lte: weeklyUntil },
        }),
      }),
    );
    expect(prismaMock.raceResult.findMany).toHaveBeenCalledWith(
      expect.objectContaining({
        where: expect.objectContaining({
          completedAt: { gte: weeklySince, lte: weeklyUntil },
        }),
      }),
    );

    // Monthly includes the 8-day-old multiplayer result
    const monthly = await service.getLeaderboard('distance', {
      period: LeaderboardPeriod.MONTHLY,
      page: 1,
      limit: 20,
    });
    expect(monthly.items.map((i) => i.user_id)).toContain('u-8d');
  });

  it('breaks ties deterministically across distance, wins, and period level', async () => {
    prismaMock.raceResult.findMany.mockResolvedValue([
      makeMultiplayerResult({
        id: 't1',
        roomId: 'tr1',
        userId: 'u-b',
        distanceMeters: 10000, // level 2, 1 win
        user: { id: 'u-b', displayName: 'B', isGuest: false },
        room: {
          id: 'tr1',
          status: RaceRoomStatus.COMPLETED,
          statsApplied: true,
          winnerId: 'u-b',
        },
      }),
      makeMultiplayerResult({
        id: 't2',
        roomId: 'tr2',
        userId: 'u-a',
        distanceMeters: 10000, // level 2, 1 win -> wins userId tie-break over u-b
        user: { id: 'u-a', displayName: 'A', isGuest: false },
        room: {
          id: 'tr2',
          status: RaceRoomStatus.COMPLETED,
          statsApplied: true,
          winnerId: 'u-a',
        },
      }),
      makeMultiplayerResult({
        id: 't3',
        roomId: 'tr3',
        userId: 'u-c',
        distanceMeters: 10000, // level 2, 0 wins -> behind u-a & u-b
        user: { id: 'u-c', displayName: 'C', isGuest: false },
        room: {
          id: 'tr3',
          status: RaceRoomStatus.COMPLETED,
          statsApplied: true,
          winnerId: 'other',
        },
      }),
    ]);

    const byDistance = await service.getLeaderboard('distance', {
      period: LeaderboardPeriod.WEEKLY,
      page: 1,
      limit: 20,
    });
    expect(byDistance.items.map((i) => i.user_id)).toEqual(['u-a', 'u-b', 'u-c']);

    const byWins = await service.getLeaderboard('wins', {
      period: LeaderboardPeriod.WEEKLY,
      page: 1,
      limit: 20,
    });
    expect(byWins.items.map((i) => i.user_id)).toEqual(['u-a', 'u-b', 'u-c']);

    const byLevel = await service.getLeaderboard('level', {
      period: LeaderboardPeriod.WEEKLY,
      page: 1,
      limit: 20,
    });
    expect(byLevel.items.map((i) => i.user_id)).toEqual(['u-a', 'u-b', 'u-c']);
    expect(byLevel.items.every((i) => i.level === 2)).toBe(true);
  });

  it('preserves all-time leaderboard behavior using aggregate User stats with deterministic orderBy', async () => {
    prismaMock.user.findMany.mockResolvedValue([
      {
        id: 'u1',
        displayName: 'Ali',
        totalDistanceMeters: 25400,
        totalWins: 4,
        level: 3,
      },
      {
        id: 'u2',
        displayName: 'Sara',
        totalDistanceMeters: 18200,
        totalWins: 2,
        level: 2,
      },
    ]);
    prismaMock.user.count.mockResolvedValue(2);

    const res = await service.getLeaderboard('wins', {
      period: LeaderboardPeriod.ALL_TIME,
      page: 1,
      limit: 10,
    });

    expect(prismaMock.race.findMany).not.toHaveBeenCalled();
    expect(prismaMock.raceResult.findMany).not.toHaveBeenCalled();
    expect(prismaMock.user.findMany).toHaveBeenCalledWith(
      expect.objectContaining({
        where: { isGuest: false },
        orderBy: [
          { totalWins: 'desc' },
          { totalDistanceMeters: 'desc' },
          { id: 'asc' },
        ],
        skip: 0,
        take: 10,
      }),
    );
    expect(res.items[0]).toEqual({
      rank: 1,
      user_id: 'u1',
      display_name: 'Ali',
      total_distance_meters: 25400,
      total_distance_km: 25.4,
      total_wins: 4,
      level: 3,
    });
    expect(res.meta).toEqual({
      page: 1,
      limit: 10,
      total: 2,
      totalPages: 1,
      hasNext: false,
      hasPrev: false,
    });
  });

  it('returns cached results when Redis cache hits', async () => {
    const cached = {
      items: [
        {
          rank: 1,
          user_id: 'cached-u1',
          display_name: 'Cached',
          total_distance_meters: 1000,
          total_distance_km: 1,
          total_wins: 1,
          level: 1,
        },
      ],
      meta: {
        page: 1,
        limit: 20,
        total: 1,
        totalPages: 1,
        hasNext: false,
        hasPrev: false,
      },
    };
    redisMock.getJson.mockResolvedValue(cached);

    const res = await service.getLeaderboard('distance', {
      period: LeaderboardPeriod.WEEKLY,
      page: 1,
      limit: 20,
    });

    expect(res).toBe(cached);
    expect(prismaMock.race.findMany).not.toHaveBeenCalled();
    expect(prismaMock.raceResult.findMany).not.toHaveBeenCalled();
  });
});

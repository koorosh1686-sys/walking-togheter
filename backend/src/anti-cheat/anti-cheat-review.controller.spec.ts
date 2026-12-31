import { AntiCheatRiskLevel, EvidenceReviewStatus, RaceRoomStatus } from '@prisma/client';
import { AntiCheatReviewController } from './anti-cheat-review.controller';

describe('AntiCheatReviewController', () => {
  const adminUser = { id: 'admin-1', isGuest: false, role: 'ADMIN' } as any;

  it('CONFIRMED_DQ decrements DQ user lifetime stats, excludes UNDER_REVIEW, and promotes next eligible winner', async () => {
    const users = new Map<string, any>([
      ['u1', { id: 'u1', totalDistanceMeters: 1000, totalCalories: 80, racesCompleted: 2, totalWins: 2, level: 1 }],
      ['u2', { id: 'u2', totalDistanceMeters: 800, totalCalories: 60, racesCompleted: 2, totalWins: 0, level: 1 }],
      ['u3', { id: 'u3', totalDistanceMeters: 900, totalCalories: 70, racesCompleted: 1, totalWins: 0, level: 1 }],
    ]);

    const raceResults = [
      {
        id: 'res-1',
        roomId: 'room-1',
        userId: 'u1',
        distanceMeters: 600,
        steps: 800,
        calories: 40,
        disqualified: false,
        countedTowardStats: true,
        antiCheatRiskLevel: AntiCheatRiskLevel.NORMAL,
        finalPosition: 1,
      },
      {
        id: 'res-2',
        roomId: 'room-1',
        userId: 'u2',
        distanceMeters: 500,
        steps: 700,
        calories: 35,
        disqualified: false,
        countedTowardStats: true,
        antiCheatRiskLevel: AntiCheatRiskLevel.NORMAL,
        finalPosition: 2,
      },
      {
        id: 'res-3',
        roomId: 'room-1',
        userId: 'u3',
        distanceMeters: 900,
        steps: 1200,
        calories: 50,
        disqualified: false,
        countedTowardStats: false,
        antiCheatRiskLevel: AntiCheatRiskLevel.UNDER_REVIEW,
        finalPosition: null,
      },
    ];

    const roomState = {
      id: 'room-1',
      status: RaceRoomStatus.COMPLETED,
      statsApplied: true,
      winnerId: 'u1',
    };

    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-1' }]),
      antiCheatEvidence: {
        update: jest.fn().mockResolvedValue({
          id: 'ev-1',
          reviewStatus: EvidenceReviewStatus.CONFIRMED_DQ,
          reviewedAt: new Date('2026-12-30T10:00:00Z'),
          reviewNote: 'Confirmed spoof',
        }),
      },
      raceRoom: {
        findUnique: jest.fn().mockImplementation(async () => ({ ...roomState })),
        update: jest.fn().mockImplementation(async ({ data }) => Object.assign(roomState, data)),
      },
      raceRoomParticipant: {
        updateMany: jest.fn().mockResolvedValue({ count: 1 }),
      },
      raceResult: {
        findMany: jest.fn().mockImplementation(async () => raceResults.map((r) => ({ ...r }))),
        updateMany: jest.fn().mockImplementation(async ({ where, data }) => {
          for (const row of raceResults) {
            if (row.roomId === where.roomId && row.userId === where.userId) {
              Object.assign(row, data);
            }
          }
          return { count: 1 };
        }),
        update: jest.fn().mockImplementation(async ({ where, data }) => {
          const row = raceResults.find((r) => r.id === where.id);
          if (row) Object.assign(row, data);
          return row;
        }),
      },
      user: {
        findUnique: jest.fn().mockImplementation(async ({ where }) => ({ ...users.get(where.id) })),
        update: jest.fn().mockImplementation(async ({ where, data }) => {
          Object.assign(users.get(where.id), data);
          return users.get(where.id);
        }),
      },
    };

    const prisma = {
      antiCheatEvidence: {
        findUnique: jest.fn().mockResolvedValue({ id: 'ev-1', roomId: 'room-1', userId: 'u1' }),
      },
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    };
    const redis = { deleteByPrefix: jest.fn().mockResolvedValue(undefined) };

    const controller = new AntiCheatReviewController(prisma as any, redis as any);
    const out = await controller.reviewEvidence(adminUser, 'ev-1', {
      status: 'CONFIRMED_DQ',
      note: 'Confirmed spoof',
    });

    expect(out.data.review_status).toBe(EvidenceReviewStatus.CONFIRMED_DQ);
    // u1 DQ'd, u3 UNDER_REVIEW excluded -> u2 promoted to winner (#1)
    expect(roomState.winnerId).toBe('u2');
    expect(raceResults.find((r) => r.userId === 'u1')?.finalPosition).toBeNull();
    expect(raceResults.find((r) => r.userId === 'u2')?.finalPosition).toBe(1);
    expect(raceResults.find((r) => r.userId === 'u3')?.finalPosition).toBeNull();

    // Lifetime stats reconciled
    expect(users.get('u1')).toMatchObject({
      totalDistanceMeters: 400,
      totalCalories: 40,
      racesCompleted: 1,
      totalWins: 1,
    });
    expect(users.get('u2')).toMatchObject({
      totalDistanceMeters: 800,
      totalWins: 1,
    });
    expect(redis.deleteByPrefix).toHaveBeenCalledWith('leaderboards:');
  });

  it('CLEARED restores stats and applies shared compareParticipantsByRank tie-breaker', async () => {
    const users = new Map<string, any>([
      ['a', { id: 'a', totalDistanceMeters: 0, totalCalories: 0, racesCompleted: 0, totalWins: 0, level: 1 }],
      ['z', { id: 'z', totalDistanceMeters: 500, totalCalories: 40, racesCompleted: 1, totalWins: 1, level: 1 }],
    ]);

    const raceResults = [
      {
        id: 'res-a',
        roomId: 'room-tie',
        userId: 'a',
        distanceMeters: 500.0,
        steps: 700, // higher steps than z -> wins tie!
        calories: 40,
        disqualified: false,
        countedTowardStats: false,
        antiCheatRiskLevel: AntiCheatRiskLevel.UNDER_REVIEW,
        finalPosition: null,
      },
      {
        id: 'res-z',
        roomId: 'room-tie',
        userId: 'z',
        distanceMeters: 500.004,
        steps: 600,
        calories: 40,
        disqualified: false,
        countedTowardStats: true,
        antiCheatRiskLevel: AntiCheatRiskLevel.NORMAL,
        finalPosition: 1,
      },
    ];

    const roomState = {
      id: 'room-tie',
      status: RaceRoomStatus.COMPLETED,
      statsApplied: true,
      winnerId: 'z',
    };

    const tx = {
      $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-tie' }]),
      antiCheatEvidence: {
        update: jest.fn().mockResolvedValue({
          id: 'ev-2',
          reviewStatus: EvidenceReviewStatus.CLEARED,
          reviewedAt: new Date('2026-12-30T11:00:00Z'),
          reviewNote: 'False positive',
        }),
      },
      raceRoom: {
        findUnique: jest.fn().mockImplementation(async () => ({ ...roomState })),
        update: jest.fn().mockImplementation(async ({ data }) => Object.assign(roomState, data)),
      },
      raceRoomParticipant: { updateMany: jest.fn().mockResolvedValue({ count: 1 }) },
      raceResult: {
        findMany: jest.fn().mockImplementation(async () => raceResults.map((r) => ({ ...r }))),
        updateMany: jest.fn().mockImplementation(async ({ where, data }) => {
          for (const row of raceResults) {
            if (row.roomId === where.roomId && row.userId === where.userId) {
              Object.assign(row, data);
            }
          }
          return { count: 1 };
        }),
        update: jest.fn().mockImplementation(async ({ where, data }) => {
          const row = raceResults.find((r) => r.id === where.id);
          if (row) Object.assign(row, data);
          return row;
        }),
      },
      user: {
        findUnique: jest.fn().mockImplementation(async ({ where }) => ({ ...users.get(where.id) })),
        update: jest.fn().mockImplementation(async ({ where, data }) => {
          Object.assign(users.get(where.id), data);
          return users.get(where.id);
        }),
      },
    };

    const prisma = {
      antiCheatEvidence: {
        findUnique: jest.fn().mockResolvedValue({ id: 'ev-2', roomId: 'room-tie', userId: 'a' }),
      },
      $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    };

    const controller = new AntiCheatReviewController(prisma as any);
    await controller.reviewEvidence(adminUser, 'ev-2', {
      status: 'CLEARED',
      note: 'False positive',
    });

    expect(roomState.winnerId).toBe('a');
    expect(raceResults.find((r) => r.userId === 'a')?.finalPosition).toBe(1);
    expect(raceResults.find((r) => r.userId === 'z')?.finalPosition).toBe(2);
    expect(users.get('a')).toMatchObject({
      totalDistanceMeters: 500,
      totalCalories: 40,
      racesCompleted: 1,
      totalWins: 1,
    });
    expect(users.get('z')).toMatchObject({
      totalDistanceMeters: 500,
      racesCompleted: 1,
      totalWins: 0,
    });
  });
});

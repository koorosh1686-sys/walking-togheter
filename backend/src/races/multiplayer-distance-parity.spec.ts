import {
  AntiCheatRiskLevel,
  RaceParticipantRole,
  RaceRoomStatus,
  RaceRoomVisibility,
  RaceType,
} from '@prisma/client';
import { AntiCheatService } from '../anti-cheat/anti-cheat.service';
import { RawTelemetryPoint } from '../anti-cheat/anti-cheat.types';
import { NotificationsService } from '../notifications/notifications.service';
import { PrismaService } from '../prisma/prisma.service';
import { RaceRoomsService } from './race-rooms.service';

function makePoint(
  offsetSec: number,
  overrides: Partial<RawTelemetryPoint> = {},
): RawTelemetryPoint {
  const baseMs = Date.UTC(2026, 11, 31, 10, 0, 0);
  return {
    recordedAt: new Date(baseMs + offsetSec * 1000),
    latitude: 35.6892,
    longitude: 51.389,
    accuracy: 10,
    distanceMeters: 0,
    steps: 0,
    calories: 0,
    speedKmh: 0,
    accelerationMagnitude: 9.81,
    hasStepSensor: true,
    mockLocation: false,
    provider: 'gps',
    ...overrides,
  };
}

function createInMemoryRoomHarness(userIds: string[]) {
  const startMs = Date.now() - 180_000;
  const endMs = startMs + 600_000;
  const roomState: any = {
    id: 'room-parity',
    roomName: 'Parity Test Room',
    creatorId: userIds[0],
    raceType: RaceType.sprint,
    durationMinutes: 10,
    capacity: Math.max(2, Math.min(4, userIds.length)),
    inviteCode: 'PAR123',
    visibility: RaceRoomVisibility.PUBLIC,
    inviteOnly: false,
    status: RaceRoomStatus.IN_PROGRESS,
    countdownSeconds: 5,
    startedAt: new Date(startMs),
    endedAt: new Date(endMs),
    expiresAt: new Date(endMs + 60_000),
    createdAt: new Date(startMs - 60_000),
    updatedAt: new Date(startMs),
    statsApplied: false,
    creator: { id: userIds[0], displayName: userIds[0], username: userIds[0], level: 1, showOnlineStatus: true },
    invitations: [],
    participants: userIds.map((uid, idx) => ({
      id: `p-${uid}`,
      roomId: 'room-parity',
      userId: uid,
      role: idx === 0 ? RaceParticipantRole.CREATOR : RaceParticipantRole.PARTICIPANT,
      isReady: true,
      isConnected: true,
      joinedAt: new Date(startMs - 30_000),
      leftAt: null,
      lastSequence: -1,
      lastSampleAt: null,
      validatedDistanceMeters: 0,
      steps: 0,
      calories: 0,
      avgSpeedKmh: 0,
      trackingQuality: 100,
      suspicionScore: 0,
      antiCheatRiskLevel: AntiCheatRiskLevel.NORMAL,
      disqualified: false,
      disqualificationReason: null,
      resultSubmitted: false,
      finishedAt: null,
      finalPosition: null,
      user: { id: uid, displayName: uid, username: uid, level: 1, showOnlineStatus: true },
    })),
  };

  const storedPoints: any[] = [];
  const tx: any = {
    $queryRaw: jest.fn().mockResolvedValue([{ id: 'room-parity' }]),
    raceRoom: {
      findUnique: jest.fn(async () => ({
        ...roomState,
        participants: roomState.participants.map((p: any) => ({ ...p })),
      })),
    },
    raceRoomParticipant: {
      findUnique: jest.fn(async ({ where }: any) => {
        const found = roomState.participants.find((p: any) => p.id === where.id);
        return found ? { ...found } : null;
      }),
      update: jest.fn(async ({ where, data }: any) => {
        const idx = roomState.participants.findIndex((p: any) => p.id === where.id);
        roomState.participants[idx] = { ...roomState.participants[idx], ...data };
        return roomState.participants[idx];
      }),
    },
    raceProgressPoint: {
      findFirst: jest.fn(async ({ where, orderBy }: any) => {
        let rows = storedPoints.filter(
          (pt) => pt.roomId === where.roomId && pt.userId === where.userId,
        );
        if (where.OR) {
          rows = rows.filter((pt) =>
            where.OR.some(
              (cond: any) =>
                (cond.clientSampleId && pt.clientSampleId === cond.clientSampleId) ||
                (cond.sampleHash && pt.sampleHash === cond.sampleHash),
            ),
          );
        }
        if (where.recordedAt?.gte) {
          rows = rows.filter((pt) => pt.recordedAt.getTime() >= where.recordedAt.gte.getTime());
        }
        if (where.recordedAt?.lte) {
          rows = rows.filter((pt) => pt.recordedAt.getTime() <= where.recordedAt.lte.getTime());
        }
        if (orderBy) {
          rows.sort(
            (a, b) =>
              b.recordedAt.getTime() - a.recordedAt.getTime() || b.sequence - a.sequence,
          );
        }
        return rows[0] ?? null;
      }),
      create: jest.fn(async ({ data }: any) => {
        storedPoints.push({ id: `pt-${storedPoints.length + 1}`, ...data });
        return data;
      }),
      findMany: jest.fn(async ({ where }: any) => {
        let rows = storedPoints.filter(
          (pt) => pt.roomId === where.roomId && pt.userId === where.userId,
        );
        if (where.recordedAt?.gte) {
          rows = rows.filter((pt) => pt.recordedAt.getTime() >= where.recordedAt.gte.getTime());
        }
        if (where.recordedAt?.lte) {
          rows = rows.filter((pt) => pt.recordedAt.getTime() <= where.recordedAt.lte.getTime());
        }
        return rows.sort(
          (a, b) =>
            a.recordedAt.getTime() - b.recordedAt.getTime() || a.sequence - b.sequence,
        );
      }),
    },
    antiCheatEvidence: {
      findFirst: jest.fn().mockResolvedValue(null),
      create: jest.fn().mockResolvedValue({}),
      update: jest.fn().mockResolvedValue({}),
    },
  };

  const prisma = {
    $transaction: jest.fn((fn: (t: typeof tx) => unknown) => fn(tx)),
    raceRoom: {
      findUnique: jest.fn(async () => ({
        ...roomState,
        participants: roomState.participants.map((p: any) => ({ ...p })),
      })),
    },
  } as unknown as PrismaService;

  const antiCheat = new AntiCheatService();
  const notifications = {
    notifyUsers: jest.fn().mockResolvedValue(undefined),
  } as unknown as NotificationsService;
  const service = new RaceRoomsService(prisma, antiCheat, notifications);

  return { service, roomState, startMs, storedPoints };
}

describe('Multiplayer Distance Parity & Scenarios A–H', () => {
  const antiCheat = new AntiCheatService();

  it('Scenario A: two stationary phones with indoor bounces and 2 stray steps over 60s earn 0m', async () => {
    const { service, startMs } = createInMemoryRoomHarness(['u1', 'u2']);

    const makeBounce = (prefix: string, baseLat: number, baseLng: number) => [
      { seq: 0, dt: 2, lat: baseLat, lng: baseLng, acc: 12, steps: 0 },
      { seq: 1, dt: 12, lat: baseLat + 0.00010, lng: baseLng + 0.00001, acc: 14, steps: 0 }, // ~11m bounce
      { seq: 2, dt: 22, lat: baseLat - 0.00008, lng: baseLng - 0.00001, acc: 15, steps: 1 }, // 1 stray step
      { seq: 3, dt: 32, lat: baseLat + 0.00015, lng: baseLng + 0.00002, acc: 13, steps: 1 }, // ~16.8m unconfirmed spike
      { seq: 4, dt: 47, lat: baseLat, lng: baseLng, acc: 12, steps: 1 }, // back home
      { seq: 5, dt: 62, lat: baseLat + 0.00004, lng: baseLng + 0.00001, acc: 12, steps: 2 }, // 2nd stray step over 60s
    ].map((s) => ({
      sequence: s.seq,
      client_sample_id: `${prefix}-${s.seq}`,
      recorded_at: new Date(startMs + s.dt * 1000).toISOString(),
      latitude: s.lat,
      longitude: s.lng,
      accuracy: s.acc,
      distance_meters: s.seq * 18, // spoofed rising client distance must be ignored
      steps: s.steps,
      calories: 0,
      speed_kmh: 0,
      acceleration_magnitude: 9.81,
      has_step_sensor: true,
    }));

    const resA = await service.submitSamples('u1', 'room-parity', makeBounce('a', 35.6892, 51.3890));
    const resB = await service.submitSamples('u2', 'room-parity', makeBounce('b', 35.7010, 51.4020));

    expect(resA.validated_distance_meters).toBe(0);
    expect(resB.validated_distance_meters).toBe(0);
  });

  it('Scenario B & C: stationary phone stays 0m while independent walkers earn accurate distances', async () => {
    const { service, startMs } = createInMemoryRoomHarness(['stat', 'fast', 'slow']);

    const statSamples = Array.from({ length: 8 }, (_, i) => ({
      sequence: i,
      client_sample_id: `stat-${i}`,
      recorded_at: new Date(startMs + (2 + i * 5) * 1000).toISOString(),
      latitude: 35.6892 + (i % 2 === 0 ? 0 : 0.00010), // alternating ~11.1m indoor bounce
      longitude: 51.3890,
      accuracy: 12,
      distance_meters: i * 11,
      steps: 0,
      calories: 0,
      speed_kmh: 0,
      acceleration_magnitude: 9.81,
      has_step_sensor: true,
    }));

    const fastSamples = Array.from({ length: 6 }, (_, i) => ({
      sequence: i,
      client_sample_id: `fast-${i}`,
      recorded_at: new Date(startMs + (2 + i * 10) * 1000).toISOString(),
      latitude: 35.6892 + i * 0.00020, // ~22.2m per 10s -> ~111m
      longitude: 51.3890,
      accuracy: 7,
      distance_meters: i * 22,
      steps: i * 28,
      calories: i * 1.1,
      speed_kmh: 8.0,
      acceleration_magnitude: 10.5,
      has_step_sensor: true,
    }));

    const slowSamples = Array.from({ length: 11 }, (_, i) => ({
      sequence: i,
      client_sample_id: `slow-${i}`,
      recorded_at: new Date(startMs + (2 + i * 4) * 1000).toISOString(),
      latitude: 35.7000 + i * 0.00003, // ~3.33m per 4s -> ~33m
      longitude: 51.4000,
      accuracy: 9,
      distance_meters: i * 3.3,
      steps: i * 5,
      calories: i * 0.25,
      speed_kmh: 3.1,
      acceleration_magnitude: 10.1,
      has_step_sensor: true,
    }));

    const [rStat, rFast, rSlow] = await Promise.all([
      service.submitSamples('stat', 'room-parity', statSamples),
      service.submitSamples('fast', 'room-parity', fastSamples),
      service.submitSamples('slow', 'room-parity', slowSamples),
    ]);

    expect(rStat.validated_distance_meters).toBe(0);
    expect(rFast.validated_distance_meters).toBeGreaterThan(100);
    expect(rFast.validated_distance_meters).toBeLessThan(125);
    expect(rSlow.validated_distance_meters).toBeGreaterThan(28);
    expect(rSlow.validated_distance_meters).toBeLessThan(40);
  });

  it('Scenario D: mirrors CanonicalDistanceTracker hold-and-confirm and guards non-finite inputs', () => {
    // Same fixture as Android CanonicalDistanceParityTest.scenarioD
    const points = [
      makePoint(0, { latitude: 35.68920, longitude: 51.38900, accuracy: 12 }),
      makePoint(1, { latitude: Number.NaN, longitude: 51.0, accuracy: 12 }),
      makePoint(1, { latitude: 35.68920, longitude: Number.POSITIVE_INFINITY, accuracy: 12 }),
      makePoint(1, { latitude: 35.68920, longitude: 51.38900, accuracy: 75 }),
      makePoint(2, { latitude: 35.68920, longitude: 51.38900, accuracy: 12 }),
      makePoint(0, { latitude: 35.68940, longitude: 51.38900, accuracy: 12 }),
      // A -> B (+16.7m bounce, 0 steps, speed=0) -> unconfirmed_stationary_bounce
      makePoint(4, { latitude: 35.68935, longitude: 51.38900, accuracy: 12 }),
      // Back to A -> clears pendingMoveCandidate
      makePoint(6, { latitude: 35.68920, longitude: 51.38900, accuracy: 12 }),
      // Two agreeing fixes beyond deadband -> accepted
      makePoint(8, { latitude: 35.68940, longitude: 51.38900, accuracy: 12 }),
      makePoint(10, { latitude: 35.68941, longitude: 51.38900, accuracy: 12 }),
    ];

    const res = antiCheat.computeVerifiedDistanceMeters(points);
    expect(res.rejectedReasons.invalid_coordinates).toBe(2);
    expect(res.rejectedReasons.poor_accuracy).toBe(1);
    expect(res.rejectedReasons.duplicate_coordinates).toBe(2);
    expect(res.rejectedReasons.unconfirmed_stationary_bounce).toBe(2);
    expect(res.acceptedSegments).toBe(1);
    expect(res.verifiedDistanceMeters).toBeGreaterThan(20);
    expect(res.verifiedDistanceMeters).toBeLessThan(27);

    // validateProgressPoint rejects NaN / negative metrics
    expect(
      antiCheat.validateProgressPoint(null, makePoint(0, { speedKmh: Number.NaN })).valid,
    ).toBe(false);
    expect(
      antiCheat.validateProgressPoint(null, makePoint(0, { distanceMeters: -5 })).valid,
    ).toBe(false);
    expect(
      antiCheat.validateProgressPoint(null, makePoint(0, { steps: -1 })).valid,
    ).toBe(false);
    expect(
      antiCheat.validateProgressPoint(null, makePoint(0, { calories: Number.POSITIVE_INFINITY })).valid,
    ).toBe(false);
  });

  it('Scenario E & H: 4 concurrent participants with duplicate retries stay isolated with zero double counting', async () => {
    const { service, startMs } = createInMemoryRoomHarness(['p1', 'p2', 'p3', 'p4']);

    const makeWalk = (prefix: string, latStep: number, lngBase: number) =>
      Array.from({ length: 6 }, (_, i) => ({
        sequence: i,
        client_sample_id: `${prefix}-${i}`,
        recorded_at: new Date(startMs + (2 + i * 8) * 1000).toISOString(),
        latitude: 35.6892 + i * latStep,
        longitude: lngBase,
        accuracy: 7,
        distance_meters: i * 15,
        steps: i * 18,
        calories: i * 0.7,
        speed_kmh: latStep === 0 ? 0 : 5.0,
        acceleration_magnitude: 10.0,
        has_step_sensor: true,
      }));

    const w1 = makeWalk('p1', 0, 51.389); // stationary (0m)
    const w2 = makeWalk('p2', 0.00010, 51.399); // ~55.6m
    const w3 = makeWalk('p3', 0, 51.409); // stationary (0m)
    const w4 = makeWalk('p4', 0.00020, 51.419); // ~111.2m

    await Promise.all([
      service.submitSamples('p1', 'room-parity', w1),
      service.submitSamples('p2', 'room-parity', w2.slice(0, 4)),
      service.submitSamples('p3', 'room-parity', w3),
      service.submitSamples('p4', 'room-parity', w4),
    ]);

    // Duplicate retry for p2 overlapping sequence 2 & 3
    const retry = await service.submitSamples('p2', 'room-parity', w2.slice(2));
    expect(retry.already_processed_count).toBe(2);
    expect(retry.accepted_count).toBe(2);

    const room = await service.getRoom('p1', 'room-parity');
    const byId = new Map(room.participants.map((p) => [p.user_id, p]));

    expect(byId.get('p1')!.distance_meters).toBe(0);
    expect(byId.get('p2')!.distance_meters).toBeGreaterThan(50);
    expect(byId.get('p2')!.distance_meters).toBeLessThan(62);
    expect(byId.get('p3')!.distance_meters).toBe(0);
    expect(byId.get('p4')!.distance_meters).toBeGreaterThan(105);
    expect(byId.get('p4')!.distance_meters).toBeLessThan(120);
  });

  it('Android-Backend exact parity on mixed fixture', () => {
    // Mirrors CanonicalDistanceParityTest.soloRunAndMultiplayer_produceIdenticalDistanceAndRejectCountsOnIdenticalFixture
    const points = [
      makePoint(0, { latitude: 35.68920, longitude: 51.38900, accuracy: 10, speedKmh: 0, steps: 0 }),
      makePoint(2, { latitude: 35.68930, longitude: 51.38900, accuracy: 12, speedKmh: 0, steps: 0 }),
      makePoint(4, { latitude: 35.68921, longitude: 51.38901, accuracy: 12, speedKmh: 0, steps: 0 }),
      makePoint(6, { latitude: 35.68960, longitude: 51.38900, accuracy: 90, speedKmh: 0, steps: 0 }),
      makePoint(8, { latitude: 35.69050, longitude: 51.38900, accuracy: 8, speedKmh: 4.32, steps: 0 }),
      makePoint(10, { latitude: 35.68926, longitude: 51.38900, accuracy: 8, speedKmh: 5.04, steps: 8 }),
      makePoint(14, { latitude: 35.68931, longitude: 51.38900, accuracy: 8, speedKmh: 5.04, steps: 16 }),
      makePoint(18, { latitude: 35.68936, longitude: 51.38900, accuracy: 8, speedKmh: 5.04, steps: 24 }),
      makePoint(22, { latitude: 35.68941, longitude: 51.38900, accuracy: 8, speedKmh: 5.04, steps: 32 }),
      makePoint(22, { latitude: 35.68990, longitude: 51.38900, accuracy: 8, speedKmh: 5.04, steps: 32 }),
    ];

    const res = antiCheat.computeVerifiedDistanceMeters(points);
    expect(res.acceptedSegments).toBe(4);
    expect(res.verifiedDistanceMeters).toBeGreaterThan(18);
    expect(res.verifiedDistanceMeters).toBeLessThan(35);
    // ~11.1m indoor bounce at 12m accuracy is below uncorroborated deadband (13.8m)
    expect(res.rejectedReasons.stationary_drift).toBe(2);
    expect(res.rejectedReasons.poor_accuracy).toBe(1);
    expect(res.rejectedReasons.gps_jump).toBe(1);
    expect(res.rejectedReasons.duplicate_or_out_of_order_timestamp).toBe(1);
  });
});

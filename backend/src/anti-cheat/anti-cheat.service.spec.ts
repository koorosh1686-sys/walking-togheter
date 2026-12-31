import { AntiCheatDecision, RaceType } from '@prisma/client';
import { AntiCheatService } from './anti-cheat.service';
import { RawTelemetryPoint } from './anti-cheat.types';

function makePoint(
  offsetSeconds: number,
  overrides: Partial<RawTelemetryPoint> = {},
): RawTelemetryPoint {
  const baseMs = Date.UTC(2026, 11, 18, 10, 0, 0);
  return {
    recordedAt: new Date(baseMs + offsetSeconds * 1000),
    latitude: 35.6892 + offsetSeconds * 0.000024, // ~2.67 m/s (~9.6 km/h)
    longitude: 51.389,
    accuracy: 8.5,
    distanceMeters: offsetSeconds * 2.67,
    steps: Math.round((offsetSeconds * 2.67) / 0.74),
    calories: offsetSeconds * 0.18,
    speedKmh: 9.6,
    accelerationMagnitude: 11.2,
    accelerometerFreqHz: 2.2,
    mockLocation: false,
    provider: 'gps',
    ...overrides,
  };
}

describe('AntiCheatService', () => {
  let service: AntiCheatService;

  beforeEach(() => {
    service = new AntiCheatService();
  });

  it('maps suspicion scores to exact decision thresholds', () => {
    expect(service.decideStatus(0, false)).toBe(AntiCheatDecision.VALID);
    expect(service.decideStatus(34, false)).toBe(AntiCheatDecision.VALID);
    expect(service.decideStatus(35, false)).toBe(AntiCheatDecision.VALID_BUT_FLAGGED);
    expect(service.decideStatus(69, false)).toBe(AntiCheatDecision.VALID_BUT_FLAGGED);
    expect(service.decideStatus(70, false)).toBe(AntiCheatDecision.NEEDS_REVIEW);
    expect(service.decideStatus(99, false)).toBe(AntiCheatDecision.NEEDS_REVIEW);
    expect(service.decideStatus(100, false)).toBe(AntiCheatDecision.INVALIDATED);
    expect(service.decideStatus(10, true)).toBe(AntiCheatDecision.INVALIDATED);
  });

  it('marks a clean running sequence as VALID and counts toward stats', () => {
    const points = [0, 12, 24, 36, 48, 60].map((s) => makePoint(s));
    const result = service.evaluateParticipant(points, {
      raceType: RaceType.sprint,
      durationMinutes: 5,
    });

    expect(result.suspicionScore).toBe(0);
    expect(result.decision).toBe(AntiCheatDecision.VALID);
    expect(result.shouldCountTowardStats).toBe(true);
    expect(result.events).toHaveLength(0);
  });

  it('auto-invalidates when mock location is detected (+100)', () => {
    const points = [
      makePoint(0),
      makePoint(12, { mockLocation: true }),
    ];
    const result = service.evaluateParticipant(points, {
      raceType: RaceType.sprint,
      durationMinutes: 10,
    });

    expect(result.mockLocationDetected).toBe(true);
    expect(result.suspicionScore).toBeGreaterThanOrEqual(100);
    expect(result.decision).toBe(AntiCheatDecision.INVALIDATED);
    expect(result.shouldCountTowardStats).toBe(false);
    expect(result.events.some((e) => e.code === 'MOCK_LOCATION')).toBe(true);
  });

  it('flags GPS jumps > 40m in under 3 seconds (+25 each)', () => {
    const points = [
      makePoint(0, { latitude: 35.6892, longitude: 51.389, distanceMeters: 0, steps: 0 }),
      // Jump ~111m in 2 seconds
      makePoint(2, { latitude: 35.6902, longitude: 51.389, distanceMeters: 111, steps: 150 }),
    ];
    const result = service.evaluateParticipant(points, {
      raceType: RaceType.sprint,
      durationMinutes: 5,
    });

    const jumpEvents = result.events.filter((e) => e.code === 'GPS_JUMP');
    expect(jumpEvents).toHaveLength(1);
    expect(jumpEvents[0].points).toBe(25);
  });

  it('flags extreme speed (> 35 km/h -> +40) and step-distance mismatch (> 40% -> +30)', () => {
    const points = [
      makePoint(0, { latitude: 35.6892, longitude: 51.389, distanceMeters: 0, steps: 0, speedKmh: 0 }),
      // ~111m in 10 seconds -> ~40 km/h, only 10 steps
      makePoint(10, { latitude: 35.6902, longitude: 51.389, distanceMeters: 111, steps: 10, speedKmh: 40 }),
    ];
    const result = service.evaluateParticipant(points, {
      raceType: RaceType.sprint,
      durationMinutes: 5,
    });

    expect(result.events.some((e) => e.code === 'SPEED_EXTREME' && e.points === 40)).toBe(true);
    expect(result.events.some((e) => e.code === 'STEP_DISTANCE_MISMATCH' && e.points === 30)).toBe(true);
    expect(result.suspicionScore).toBe(70);
    expect(result.decision).toBe(AntiCheatDecision.NEEDS_REVIEW);
    expect(result.shouldCountTowardStats).toBe(false);
  });

  it('flags unrealistic shaking frequency (> 3.5 Hz -> +25) and GPS signal loss (> 45s -> +15)', () => {
    const points = [
      makePoint(0, { accelerometerFreqHz: 4.2 }),
      makePoint(60, { distanceMeters: 160, steps: 216 }),
    ];
    const result = service.evaluateParticipant(points, {
      raceType: RaceType.sprint,
      durationMinutes: 15,
    });

    expect(result.events.some((e) => e.code === 'UNNATURAL_SHAKING_FREQ' && e.points === 25)).toBe(true);
    expect(result.events.some((e) => e.code === 'GPS_SIGNAL_LOSS' && e.points === 15)).toBe(true);
    expect(result.suspicionScore).toBe(40);
    expect(result.decision).toBe(AntiCheatDecision.VALID_BUT_FLAGGED);
    expect(result.shouldCountTowardStats).toBe(true);
  });

  it('rejects out-of-order timestamps in real-time validation', () => {
    const prev = makePoint(20);
    const older = makePoint(10);
    const check = service.validateProgressPoint(prev, older);
    expect(check.valid).toBe(false);
  });

  it('flags sustained vehicle motion with minimal steps when device has a step sensor', () => {
    const points = [
      makePoint(0, { distanceMeters: 0, steps: 0, speedKmh: 16, hasStepSensor: true }),
      makePoint(6, { latitude: 35.68944, distanceMeters: 27, steps: 1, speedKmh: 16, hasStepSensor: true }),
      makePoint(12, { latitude: 35.68968, distanceMeters: 54, steps: 1, speedKmh: 16, hasStepSensor: true }),
      makePoint(18, { latitude: 35.68992, distanceMeters: 81, steps: 2, speedKmh: 16, hasStepSensor: true }),
    ];
    const result = service.evaluateMultiplayerTelemetry(points, {
      raceType: RaceType.sprint,
      durationMinutes: 10,
    });

    expect(result.events.some((e) => e.code === 'VEHICLE_MOTION_PATTERN')).toBe(true);
    expect(result.suspicionScore).toBeGreaterThanOrEqual(35);
    expect(result.evidenceSummary).toContain('VEHICLE_MOTION_PATTERN');
  });

  it('flags duplicate sampleHash replay and synthetic repeated intervals', () => {
    const points = [0, 5, 10, 15, 20, 25].map((s, idx) =>
      makePoint(s, {
        latitude: 35.6892 + idx * 0.00012,
        distanceMeters: idx * 13.3,
        steps: idx * 18,
        sampleHash: idx <= 2 ? 'dup-hash-1' : `uniq-${idx}`,
      }),
    );
    const result = service.evaluateMultiplayerTelemetry(points, {
      raceType: RaceType.sprint,
      durationMinutes: 10,
    });

    expect(result.events.some((e) => e.code === 'REPLAY_SUSPECTED')).toBe(true);
    expect(result.events.some((e) => e.code === 'REPEATED_PATTERN_DETECTED')).toBe(true);
  });

  it('gracefully avoids gyroscope/step false positives when sensors are unavailable', () => {
    const points = [0, 6, 12, 18].map((s) =>
      makePoint(s, {
        hasStepSensor: false,
        hasGyroSensor: false,
        steps: 0,
        speedKmh: 10.5,
      }),
    );
    const result = service.evaluateMultiplayerTelemetry(points, {
      raceType: RaceType.sprint,
      durationMinutes: 10,
    });

    expect(result.events.some((e) => e.code === 'VEHICLE_MOTION_PATTERN')).toBe(false);
    expect(result.events.some((e) => e.code === 'GYRO_CADENCE_MISMATCH')).toBe(false);
  });

  it('caps GPS_JUMP penalty so noisy glitches alone do not auto-invalidate a runner', () => {
    const points = [
      makePoint(0, { latitude: 35.6892, longitude: 51.389, distanceMeters: 0, steps: 0, speedKmh: 9 }),
      makePoint(2, { latitude: 35.6902, longitude: 51.389, distanceMeters: 111, steps: 150, speedKmh: 9 }),
      makePoint(4, { latitude: 35.6892, longitude: 51.389, distanceMeters: 222, steps: 300, speedKmh: 9 }),
      makePoint(6, { latitude: 35.6902, longitude: 51.389, distanceMeters: 333, steps: 450, speedKmh: 9 }),
      makePoint(8, { latitude: 35.6892, longitude: 51.389, distanceMeters: 444, steps: 600, speedKmh: 9 }),
      makePoint(10, { latitude: 35.6902, longitude: 51.389, distanceMeters: 555, steps: 750, speedKmh: 9 }),
    ];
    const result = service.evaluateParticipant(points, {
      raceType: RaceType.sprint,
      durationMinutes: 10,
    });

    const jumpEvents = result.events.filter((e) => e.code === 'GPS_JUMP');
    expect(jumpEvents.length).toBeLessThanOrEqual(3);
    const jumpPoints = jumpEvents.reduce((sum, e) => sum + e.points, 0);
    expect(jumpPoints).toBeLessThanOrEqual(75);
  });

  it('recomputes verifiedDistanceMeters server-side and ignores spoofed client distance_meters', () => {
    const points = [
      makePoint(0, { latitude: 35.6892, longitude: 51.389, accuracy: 8, distanceMeters: 0, steps: 0 }),
      makePoint(10, { latitude: 35.6892, longitude: 51.389, accuracy: 8, distanceMeters: 5000, steps: 0 }),
      makePoint(20, { latitude: 35.68922, longitude: 51.38901, accuracy: 10, distanceMeters: 9999, steps: 0 }),
    ];
    const result = service.evaluateParticipant(points, {
      raceType: RaceType.sprint,
      durationMinutes: 10,
    });

    expect(result.verifiedDistanceMeters).toBe(0);
  });

  it('rejects stationary GPS drift while accumulating genuine slow walking distance', () => {
    // Stationary desk jitter (±3-5m around anchor at 12m accuracy -> deadband 7.8m)
    const stationary = [
      makePoint(0, { latitude: 35.68920, longitude: 51.38900, accuracy: 12, steps: 0, speedKmh: 0 }),
      makePoint(2, { latitude: 35.68923, longitude: 51.38901, accuracy: 12, steps: 0, speedKmh: 0.2 }),
      makePoint(4, { latitude: 35.68917, longitude: 51.38899, accuracy: 14, steps: 0, speedKmh: 0.1 }),
      makePoint(6, { latitude: 35.68924, longitude: 51.38902, accuracy: 15, steps: 0, speedKmh: 0.2 }),
      makePoint(8, { latitude: 35.68918, longitude: 51.38900, accuracy: 12, steps: 0, speedKmh: 0.1 }),
    ];
    const stationaryRes = service.computeVerifiedDistanceMeters(stationary);
    expect(stationaryRes.verifiedDistanceMeters).toBe(0);
    expect(stationaryRes.rejectedReasons.stationary_drift).toBeGreaterThanOrEqual(4);

    // Genuine slow walking (~1 m/s -> ~2m per 2s) with step counter evidence
    const walking = [0, 2, 4, 6, 8, 10].map((s, idx) =>
      makePoint(s, {
        latitude: 35.68920 + idx * 0.000025, // ~2.78m per 2s
        longitude: 51.38900,
        accuracy: 10,
        steps: idx * 4,
        speedKmh: 5.0,
        hasStepSensor: true,
      }),
    );
    const walkingRes = service.computeVerifiedDistanceMeters(walking);
    expect(walkingRes.verifiedDistanceMeters).toBeGreaterThan(10);
    expect(walkingRes.acceptedSegments).toBe(5);
  });

  it('excludes poor accuracy, duplicate timestamps, mock locations, and GPS jumps from verified distance', () => {
    const points = [
      makePoint(0, { latitude: 35.6892, longitude: 51.389, accuracy: 8, steps: 0 }),
      makePoint(2, { latitude: 35.6895, longitude: 51.389, accuracy: 85, steps: 10 }), // poor accuracy
      makePoint(2, { latitude: 35.6895, longitude: 51.389, accuracy: 8, steps: 10, mockLocation: true }), // mock
      makePoint(0, { latitude: 35.6893, longitude: 51.389, accuracy: 8, steps: 10 }), // duplicate timestamp
      makePoint(2, { latitude: 35.6905, longitude: 51.389, accuracy: 8, steps: 20 }), // jump >40m in <3s
    ];
    const res = service.computeVerifiedDistanceMeters(points);
    expect(res.verifiedDistanceMeters).toBe(0);
    expect(res.rejectedReasons.poor_accuracy).toBe(1);
    expect(res.rejectedReasons.mock_location).toBe(1);
    expect(res.rejectedReasons.gps_jump).toBe(1);
  });

  it('haversineMeters handles antipodal and non-finite coordinates without returning NaN', () => {
    const { haversineMeters } = require('../common/utils/geo.util');
    expect(Number.isFinite(haversineMeters(0, 0, 0, 180))).toBe(true);
    expect(haversineMeters(0, 0, 0, 180)).toBeGreaterThan(20_000_000);
    expect(haversineMeters(90, 0, -90, 0)).toBeGreaterThan(20_000_000);
    expect(haversineMeters(Number.NaN, 51.0, 35.0, 51.0)).toBe(0);
    expect(haversineMeters(35.0, Number.POSITIVE_INFINITY, 35.0, 51.0)).toBe(0);
  });

  it('does not double-penalize or credit fake return distance on isolated multipath GPS spike', () => {
    // 0s at A, 2s wild spike to B (~111m), 4s back near A (+3m real move), 6s +3m real move
    const points = [
      makePoint(0, { latitude: 35.68920, longitude: 51.38900, accuracy: 8, distanceMeters: 0, steps: 0, speedKmh: 5 }),
      makePoint(2, { latitude: 35.69020, longitude: 51.38900, accuracy: 8, distanceMeters: 111, steps: 4, speedKmh: 5 }),
      makePoint(4, { latitude: 35.68923, longitude: 51.38900, accuracy: 8, distanceMeters: 222, steps: 8, speedKmh: 5 }),
      makePoint(6, { latitude: 35.68926, longitude: 51.38900, accuracy: 8, distanceMeters: 225, steps: 12, speedKmh: 5 }),
    ];

    const evalRes = service.evaluateParticipant(points, {
      raceType: RaceType.sprint,
      durationMinutes: 10,
    });
    const jumpEvents = evalRes.events.filter((e) => e.code === 'GPS_JUMP');
    expect(jumpEvents).toHaveLength(1);

    const distRes = service.computeVerifiedDistanceMeters(points);
    expect(distRes.rejectedReasons.gps_jump).toBe(1);
    expect(distRes.verifiedDistanceMeters).toBeLessThan(15);
  });

  it('relocates GPS anchor after two consecutive agreeing fixes or >=20s gap', () => {
    // 2 consecutive fixes near B (within 35m of each other) relocate anchor
    const twoAgree = [
      makePoint(0, { latitude: 35.68920, longitude: 51.38900, accuracy: 8, steps: 0, speedKmh: 5 }),
      makePoint(2, { latitude: 35.69020, longitude: 51.38900, accuracy: 8, steps: 4, speedKmh: 5 }), // rejected candidate
      makePoint(4, { latitude: 35.69025, longitude: 51.38900, accuracy: 8, steps: 8, speedKmh: 5 }), // confirms relocation (~5.5m from candidate)
      makePoint(6, { latitude: 35.69030, longitude: 51.38900, accuracy: 8, steps: 12, speedKmh: 5 }), // normal move (~5.5m from B)
    ];
    const twoAgreeRes = service.computeVerifiedDistanceMeters(twoAgree);
    expect(twoAgreeRes.rejectedReasons.gps_jump).toBe(2);
    expect(twoAgreeRes.verifiedDistanceMeters).toBeGreaterThan(2);
    expect(twoAgreeRes.verifiedDistanceMeters).toBeLessThan(15);

    // Long gap >= 20s relocates anchor without counting teleport jump distance
    const longGap = [
      makePoint(0, { latitude: 35.68920, longitude: 51.38900, accuracy: 8, steps: 0, speedKmh: 5 }),
      makePoint(25, { latitude: 35.69500, longitude: 51.38900, accuracy: 8, steps: 10, speedKmh: 5 }), // ~645m in 25s -> jump (>65km/h)
      makePoint(27, { latitude: 35.69505, longitude: 51.38900, accuracy: 8, steps: 14, speedKmh: 5 }), // ~5.5m from relocated anchor
    ];
    const longGapRes = service.computeVerifiedDistanceMeters(longGap);
    expect(longGapRes.verifiedDistanceMeters).toBeGreaterThan(2);
    expect(longGapRes.verifiedDistanceMeters).toBeLessThan(20);
  });

  it('guards non-finite accelerometerFreqHz safely without NaN suspicion score', () => {
    const points = [
      makePoint(0, { accelerometerFreqHz: Number.NaN }),
      makePoint(12, { accelerometerFreqHz: Number.POSITIVE_INFINITY }),
    ];
    const res = service.evaluateParticipant(points, {
      raceType: RaceType.sprint,
      durationMinutes: 10,
    });
    expect(Number.isFinite(res.suspicionScore)).toBe(true);
    expect(res.events.some((e) => e.code === 'UNNATURAL_SHAKING_FREQ')).toBe(false);
  });
});


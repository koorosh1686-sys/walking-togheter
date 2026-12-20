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
});

import { Injectable, Logger, Optional } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import {
  AntiCheatDecision,
  AntiCheatRiskLevel,
  RaceType,
} from '@prisma/client';
import { haversineMeters } from '../common/utils/geo.util';
import {
  AntiCheatEvaluationResult,
  EvaluateRaceOptions,
  MultiplayerAntiCheatResult,
  RawTelemetryPoint,
  SuspicionEvent,
} from './anti-cheat.types';

/**
 * Server-authoritative Anti-Cheat Engine for Walking Together.
 *
 * The client may send a temporary local suspicion score, but this service ALWAYS
 * re-evaluates all stored raw GPS & sensor telemetry points at finalization to
 * make the binding validity decision.
 */
@Injectable()
export class AntiCheatService {
  private readonly logger = new Logger(AntiCheatService.name);

  // Average walking/running stride length midpoint (spec: 0.70 - 0.78m)
  static readonly AVG_STEP_LENGTH_METERS = 0.74;
  static readonly MAX_STEP_MISMATCH_RATIO = 0.4;

  // Threshold constants
  static readonly GPS_JUMP_DISTANCE_METERS = 40;
  static readonly GPS_JUMP_MAX_SECONDS = 3;
  static readonly SPEED_WARN_KMH = 28;
  static readonly SPEED_EXTREME_KMH = 35;
  static readonly SIGNAL_LOSS_SECONDS = 45;
  static readonly SPRINT_PAUSE_SECONDS = 120;
  static readonly SHAKE_FREQ_HZ = 3.5;
  static readonly HIGH_ACCEL_MAGNITUDE = 20.0;
  static readonly POOR_ACCURACY_METERS = 100;
  static readonly MAX_USABLE_ACCURACY_METERS = 65;
  static readonly DUPLICATE_COORD_EPSILON_METERS = 0.01;
  static readonly MIN_STATIONARY_DEADBAND_METERS = 3.5;
  static readonly MAX_STATIONARY_DEADBAND_METERS = 25.0;
  static readonly DEFAULT_ACCURACY_MULTIPLIER = 0.65;
  static readonly MIN_STATIONARY_UNCORROBORATED_DEADBAND_METERS = 6.5;
  static readonly MAX_STATIONARY_UNCORROBORATED_DEADBAND_METERS = 30.0;
  static readonly UNCORROBORATED_ACCURACY_MULTIPLIER = 1.15;
  static readonly MOVING_SPEED_MPS = 0.8;
  static readonly MIN_WALK_STEP_RATE_PER_SEC = 0.4;
  static readonly STEP_BURST_MAX_SECONDS = 6.0;
  static readonly MIN_STEP_CONFIRMED_METERS = 2.0;
  static readonly MAX_METERS_PER_STEP = 1.5;
  static readonly FUTURE_SKEW_MS = 120_000;

  private readonly suspiciousThreshold: number;
  private readonly reviewThreshold: number;
  private readonly disqualifyThreshold: number;

  constructor(@Optional() config?: ConfigService) {
    this.suspiciousThreshold =
      config?.get<number>('ANTI_CHEAT_SUSPICIOUS_THRESHOLD') ?? 35;
    this.reviewThreshold =
      config?.get<number>('ANTI_CHEAT_REVIEW_THRESHOLD') ?? 70;
    this.disqualifyThreshold =
      config?.get<number>('ANTI_CHEAT_DISQUALIFY_THRESHOLD') ?? 100;
  }

  /**
   * Maps a cumulative suspicion score (+ mock location flag) to a final decision.
   */
  decideStatus(
    totalScore: number,
    mockLocationDetected: boolean,
  ): AntiCheatDecision {
    if (mockLocationDetected || totalScore >= this.disqualifyThreshold) {
      return AntiCheatDecision.INVALIDATED;
    }
    if (totalScore >= this.reviewThreshold) {
      return AntiCheatDecision.NEEDS_REVIEW;
    }
    if (totalScore >= this.suspiciousThreshold) {
      return AntiCheatDecision.VALID_BUT_FLAGGED;
    }
    return AntiCheatDecision.VALID;
  }

  decideRiskLevel(
    totalScore: number,
    mockLocationDetected: boolean,
  ): AntiCheatRiskLevel {
    if (mockLocationDetected || totalScore >= this.disqualifyThreshold) {
      return AntiCheatRiskLevel.DISQUALIFIED;
    }
    if (totalScore >= this.reviewThreshold) {
      return AntiCheatRiskLevel.UNDER_REVIEW;
    }
    if (totalScore >= this.suspiciousThreshold) {
      return AntiCheatRiskLevel.SUSPICIOUS;
    }
    return AntiCheatRiskLevel.NORMAL;
  }

  /**
   * Evaluates a single incoming progress point for real-time sanity checking
   * against the user's previous stored point.
   */
  validateProgressPoint(
    previous: RawTelemetryPoint | null,
    current: RawTelemetryPoint,
  ): { valid: boolean; reason?: string; quickEvents: SuspicionEvent[] } {
    const quickEvents: SuspicionEvent[] = [];

    if (
      !Number.isFinite(current.latitude) ||
      !Number.isFinite(current.longitude) ||
      current.latitude < -90 ||
      current.latitude > 90 ||
      current.longitude < -180 ||
      current.longitude > 180
    ) {
      return {
        valid: false,
        reason: 'GPS coordinates are out of valid geographic bounds.',
        quickEvents,
      };
    }

    if (current.recordedAt.getTime() > Date.now() + AntiCheatService.FUTURE_SKEW_MS) {
      return {
        valid: false,
        reason: 'Telemetry timestamp is too far in the future.',
        quickEvents,
      };
    }

    if (
      !Number.isFinite(current.accuracy) ||
      current.accuracy < 0 ||
      current.accuracy > 5000
    ) {
      return {
        valid: false,
        reason: 'GPS accuracy value is invalid.',
        quickEvents,
      };
    }

    if (Number.isNaN(current.recordedAt.getTime())) {
      return {
        valid: false,
        reason: 'Telemetry timestamp is invalid.',
        quickEvents,
      };
    }

    if (
      !Number.isFinite(current.distanceMeters) ||
      current.distanceMeters < 0 ||
      !Number.isFinite(current.steps) ||
      current.steps < 0 ||
      !Number.isFinite(current.calories) ||
      current.calories < 0 ||
      !Number.isFinite(current.speedKmh) ||
      current.speedKmh < 0
    ) {
      return {
        valid: false,
        reason: 'Telemetry numeric metrics must be finite and non-negative.',
        quickEvents,
      };
    }

    if (previous) {
      if (current.recordedAt.getTime() <= previous.recordedAt.getTime()) {
        return {
          valid: false,
          reason: 'Progress point timestamp must be strictly later than the previous update.',
          quickEvents,
        };
      }
      if (current.steps < previous.steps) {
        return {
          valid: false,
          reason: 'Reported cumulative steps cannot decrease.',
          quickEvents,
        };
      }
    }

    if (current.mockLocation) {
      quickEvents.push({
        code: 'MOCK_LOCATION',
        points: 100,
        timestamp: current.recordedAt.toISOString(),
        message: 'Mock GPS provider reported by client.',
      });
    }

    return { valid: true, quickEvents };
  }

  /**
   * Full server-side evaluation across all raw telemetry points collected during a race.
   */
  evaluateParticipant(
    rawPoints: RawTelemetryPoint[],
    options: EvaluateRaceOptions,
  ): AntiCheatEvaluationResult {
    const points = [...rawPoints].sort(
      (a, b) =>
        a.recordedAt.getTime() - b.recordedAt.getTime() ||
        (a.sequence ?? 0) - (b.sequence ?? 0),
    );

    const events: SuspicionEvent[] = [];
    let mockLocationDetected = false;
    let gpsJumpCount = 0;
    let speedWarnCount = 0;
    let speedExtremeCount = 0;
    let shakeFreqFlagged = false;
    let highAccelNoStepsCount = 0;
    let signalLossCount = 0;
    let pauseFlagged = false;
    let poorAccuracyPoints = 0;

    // Track stationary window for Sprint abnormal pause detection using real geo displacement
    let stationaryStartMs: number | null = null;
    let stationaryAnchorPoint: RawTelemetryPoint | null = null;
    let lastGoodPoint: RawTelemetryPoint | null = null;
    let pendingJumpCandidate: RawTelemetryPoint | null = null;

    for (let i = 0; i < points.length; i++) {
      const curr = points[i];
      const tsIso = curr.recordedAt.toISOString();

      // 1. Mock Location Detection (+100 -> auto-invalidate)
      const suspiciousProvider = curr.provider?.toLowerCase().includes('mock') ?? false;
      if ((curr.mockLocation || suspiciousProvider) && !mockLocationDetected) {
        mockLocationDetected = true;
        events.push({
          code: 'MOCK_LOCATION',
          points: 100,
          timestamp: tsIso,
          message: 'Mock location or simulated GPS provider detected during race.',
          metadata: { provider: curr.provider },
        });
      }

      // Poor accuracy counter
      if (curr.accuracy > AntiCheatService.POOR_ACCURACY_METERS) {
        poorAccuracyPoints++;
      }

      // 5a. Accelerometer frequency detection (> 3.5 Hz -> +25)
      if (
        !shakeFreqFlagged &&
        typeof curr.accelerometerFreqHz === 'number' &&
        Number.isFinite(curr.accelerometerFreqHz) &&
        curr.accelerometerFreqHz > AntiCheatService.SHAKE_FREQ_HZ
      ) {
        shakeFreqFlagged = true;
        events.push({
          code: 'UNNATURAL_SHAKING_FREQ',
          points: 25,
          timestamp: tsIso,
          message: `Unnatural oscillation frequency detected (${curr.accelerometerFreqHz.toFixed(2)} Hz > 3.5 Hz).`,
          metadata: { frequency_hz: Number(curr.accelerometerFreqHz.toFixed(2)) },
        });
      }

      if (i === 0) {
        stationaryStartMs = curr.recordedAt.getTime();
        stationaryAnchorPoint = curr;
        lastGoodPoint = curr;
        continue;
      }

      const prev = points[i - 1];
      const jumpRef = lastGoodPoint ?? prev;
      const timeDiffSec = (curr.recordedAt.getTime() - jumpRef.recordedAt.getTime()) / 1000;
      const geoDeltaMeters = haversineMeters(
        jumpRef.latitude,
        jumpRef.longitude,
        curr.latitude,
        curr.longitude,
      );
      const rawTimeDiffSec = (curr.recordedAt.getTime() - prev.recordedAt.getTime()) / 1000;
      const stepDelta = Math.max(0, curr.steps - prev.steps);
      const reportedDistDelta = Math.max(0, curr.distanceMeters - prev.distanceMeters);

      // 2. GPS Jump Detection: > 40 meters in less than 3 seconds -> +25 per jump (capped at 3)
      // Preserve lastGoodPoint on isolated spikes so a single multipath glitch returning to the
      // real path does not trigger a second GPS_JUMP penalty.
      const isJump =
        timeDiffSec > 0 &&
        timeDiffSec < AntiCheatService.GPS_JUMP_MAX_SECONDS &&
        geoDeltaMeters > AntiCheatService.GPS_JUMP_DISTANCE_METERS;
      if (isJump) {
        const agreesWithPending =
          pendingJumpCandidate !== null &&
          haversineMeters(
            pendingJumpCandidate.latitude,
            pendingJumpCandidate.longitude,
            curr.latitude,
            curr.longitude,
          ) <= 35;
        if (agreesWithPending) {
          // Two consecutive fixes agree at the new location: confirmed jump/relocation
          lastGoodPoint = curr;
          pendingJumpCandidate = null;
        } else {
          pendingJumpCandidate = curr;
          if (gpsJumpCount < 3) {
            gpsJumpCount++;
            events.push({
              code: 'GPS_JUMP',
              points: 25,
              timestamp: tsIso,
              message: `GPS jump detected: ${geoDeltaMeters.toFixed(1)}m in ${timeDiffSec.toFixed(2)}s.`,
              metadata: {
                distance_meters: Number(geoDeltaMeters.toFixed(1)),
                time_diff_seconds: Number(timeDiffSec.toFixed(2)),
              },
            });
          }
        }
        // Skip speed/pause checks against the rejected spike point
        continue;
      } else {
        pendingJumpCandidate = null;
        lastGoodPoint = curr;
      }

      // 3. Unrealistic Speed Detection (>35 km/h -> +40, >28 km/h -> +20)
      const computedSpeedKmh =
        timeDiffSec >= 1 ? (geoDeltaMeters / timeDiffSec) * 3.6 : 0;
      const effectiveSpeedKmh = Math.max(computedSpeedKmh, curr.speedKmh || 0);

      if (effectiveSpeedKmh > AntiCheatService.SPEED_EXTREME_KMH && geoDeltaMeters > 15) {
        if (speedExtremeCount < 2) {
          speedExtremeCount++;
          events.push({
            code: 'SPEED_EXTREME',
            points: 40,
            timestamp: tsIso,
            message: `Extreme speed detected (${effectiveSpeedKmh.toFixed(1)} km/h > 35 km/h).`,
            metadata: { speed_kmh: Number(effectiveSpeedKmh.toFixed(1)) },
          });
        }
      } else if (
        effectiveSpeedKmh > AntiCheatService.SPEED_WARN_KMH &&
        geoDeltaMeters > 15
      ) {
        if (speedWarnCount < 2) {
          speedWarnCount++;
          events.push({
            code: 'SPEED_UNREALISTIC',
            points: 20,
            timestamp: tsIso,
            message: `Unrealistic running speed detected (${effectiveSpeedKmh.toFixed(1)} km/h > 28 km/h).`,
            metadata: { speed_kmh: Number(effectiveSpeedKmh.toFixed(1)) },
          });
        }
      }

      // 5b. High acceleration without corresponding step detection (+20)
      if (
        highAccelNoStepsCount < 2 &&
        curr.accelerationMagnitude > AntiCheatService.HIGH_ACCEL_MAGNITUDE &&
        stepDelta <= 1 &&
        reportedDistDelta < 10
      ) {
        highAccelNoStepsCount++;
        events.push({
          code: 'HIGH_ACCEL_NO_STEPS',
          points: 20,
          timestamp: tsIso,
          message: `High acceleration (${curr.accelerationMagnitude.toFixed(1)} m/s²) detected without step progression.`,
          metadata: {
            acceleration_magnitude: Number(curr.accelerationMagnitude.toFixed(1)),
            step_delta: stepDelta,
          },
        });
      }

      // 6a. GPS Signal Loss (> 45s gap between consecutive updates -> +15)
      if (rawTimeDiffSec > AntiCheatService.SIGNAL_LOSS_SECONDS && signalLossCount < 2) {
        signalLossCount++;
        events.push({
          code: 'GPS_SIGNAL_LOSS',
          points: 15,
          timestamp: tsIso,
          message: `No GPS update for ${Math.round(rawTimeDiffSec)} seconds during active race.`,
          metadata: { gap_seconds: Math.round(rawTimeDiffSec) },
        });
      }

      // 6b. Abnormal long stationary pause in Sprint races (+12)
      if (options.raceType === RaceType.sprint && !pauseFlagged) {
        const moveFromAnchor = stationaryAnchorPoint
          ? haversineMeters(
              stationaryAnchorPoint.latitude,
              stationaryAnchorPoint.longitude,
              curr.latitude,
              curr.longitude,
            )
          : 0;
        if (moveFromAnchor >= 5) {
          stationaryStartMs = curr.recordedAt.getTime();
          stationaryAnchorPoint = curr;
        } else if (stationaryStartMs !== null) {
          const idleSec = (curr.recordedAt.getTime() - stationaryStartMs) / 1000;
          if (idleSec >= AntiCheatService.SPRINT_PAUSE_SECONDS) {
            pauseFlagged = true;
            events.push({
              code: 'ABNORMAL_PAUSE',
              points: 12,
              timestamp: tsIso,
              message: `Stationary period of ${Math.round(idleSec)}s detected during Sprint race.`,
              metadata: { idle_seconds: Math.round(idleSec) },
            });
          }
        }
      }
    }

    // Recompute authoritative distance strictly server-side from validated Haversine segments
    // (never blindly trust client-reported cumulative distance_meters)
    const lastPoint = points.length > 0 ? points[points.length - 1] : null;
    const distanceComputation = this.computeVerifiedDistanceMeters(points);
    const verifiedDistanceMeters = points.length > 0
      ? Number(distanceComputation.verifiedDistanceMeters.toFixed(2))
      : (options.fallbackDistanceMeters ?? 0);
    const verifiedSteps = lastPoint
      ? lastPoint.steps
      : (options.fallbackSteps ?? 0);
    const verifiedCalories = lastPoint
      ? lastPoint.calories
      : (options.fallbackCalories ?? 0);

    // 4. Step-to-Distance Mismatch (> 40% -> +30), skipped when device lacks step sensor
    const deviceHasStepSensor =
      points.length === 0 || !points.every((p) => p.hasStepSensor === false);
    const expectedDistance = verifiedSteps * AntiCheatService.AVG_STEP_LENGTH_METERS;
    if (deviceHasStepSensor && verifiedDistanceMeters >= 100) {
      const mismatchRatio =
        Math.abs(verifiedDistanceMeters - expectedDistance) / verifiedDistanceMeters;
      if (mismatchRatio > AntiCheatService.MAX_STEP_MISMATCH_RATIO) {
        events.push({
          code: 'STEP_DISTANCE_MISMATCH',
          points: 30,
          timestamp: (lastPoint?.recordedAt ?? new Date()).toISOString(),
          message: `Expected ~${Math.round(expectedDistance)}m from ${verifiedSteps} steps vs ${Math.round(verifiedDistanceMeters)}m reported (${Math.round(mismatchRatio * 100)}% mismatch).`,
          metadata: {
            expected_distance_meters: Number(expectedDistance.toFixed(1)),
            actual_distance_meters: Number(verifiedDistanceMeters.toFixed(1)),
            mismatch_percent: Math.round(mismatchRatio * 100),
          },
        });
      }
    } else if (deviceHasStepSensor && verifiedSteps >= 400 && verifiedDistanceMeters < 50) {
      events.push({
        code: 'STEP_DISTANCE_MISMATCH',
        points: 30,
        timestamp: (lastPoint?.recordedAt ?? new Date()).toISOString(),
        message: `${verifiedSteps} steps recorded with only ${Math.round(verifiedDistanceMeters)}m displacement.`,
        metadata: {
          steps: verifiedSteps,
          actual_distance_meters: Number(verifiedDistanceMeters.toFixed(1)),
        },
      });
    }

    // Optional conservative GPS accuracy check (+10 if > 50% of >=5 fixes are worse than 100m)
    if (points.length >= 5 && poorAccuracyPoints / points.length > 0.5) {
      events.push({
        code: 'POOR_GPS_ACCURACY',
        points: 10,
        timestamp: (lastPoint?.recordedAt ?? new Date()).toISOString(),
        message: `${poorAccuracyPoints} of ${points.length} GPS fixes exceeded 100m inaccuracy.`,
        metadata: {
          poor_points: poorAccuracyPoints,
          total_points: points.length,
        },
      });
    }

    const totalScore = events.reduce((sum, e) => sum + e.points, 0);
    const decision = this.decideStatus(totalScore, mockLocationDetected);
    const shouldCountTowardStats =
      decision === AntiCheatDecision.VALID ||
      decision === AntiCheatDecision.VALID_BUT_FLAGGED;

    if (decision === AntiCheatDecision.INVALIDATED) {
      this.logger.warn(
        `Race result invalidated (score=${totalScore}, mock=${mockLocationDetected}): ${events.map((e) => e.code).join(', ')}`,
      );
    }

    return {
      suspicionScore: totalScore,
      decision,
      mockLocationDetected,
      shouldCountTowardStats,
      events,
      verifiedDistanceMeters,
      verifiedSteps,
      verifiedCalories,
    };
  }

  /**
   * Advanced multi-signal anti-cheat evaluation for multiplayer race rooms.
   * Combines GPS physics, sensor consistency (accelerometer + gyroscope + step counter),
   * slow-vehicle cadence heuristics, stationary oscillation patterns, and replay checks.
   * Always degrades conservatively when a device lacks gyroscope or hardware step sensors.
   */
  evaluateMultiplayerTelemetry(
    rawPoints: RawTelemetryPoint[],
    options: EvaluateRaceOptions,
  ): MultiplayerAntiCheatResult {
    const base = this.evaluateParticipant(rawPoints, options);
    const points = [...rawPoints].sort(
      (a, b) =>
        a.recordedAt.getTime() - b.recordedAt.getTime() ||
        (a.sequence ?? 0) - (b.sequence ?? 0),
    );
    const extraEvents: SuspicionEvent[] = [];

    let vehicleIntervals = 0;
    let repeatedPatternCount = 0;
    let gyroMismatchCount = 0;
    let poorAccuracyCount = 0;
    const seenHashes = new Set<string>();
    let duplicateCount = 0;
    let lastDeltaDist = -1;
    let lastDeltaTime = -1;

    for (let i = 0; i < points.length; i++) {
      const curr = points[i];
      if (curr.accuracy > AntiCheatService.POOR_ACCURACY_METERS) {
        poorAccuracyCount++;
      }
      if (curr.sampleHash) {
        if (seenHashes.has(curr.sampleHash)) {
          duplicateCount++;
        } else {
          seenHashes.add(curr.sampleHash);
        }
      }
      if (i === 0) continue;

      const prev = points[i - 1];
      const dtSec = (curr.recordedAt.getTime() - prev.recordedAt.getTime()) / 1000;
      const geoDelta = haversineMeters(
        prev.latitude,
        prev.longitude,
        curr.latitude,
        curr.longitude,
      );
      const stepDelta = Math.max(0, curr.steps - prev.steps);
      const computedSpeedKmh = dtSec >= 1 ? (geoDelta / dtSec) * 3.6 : 0;
      const speed = Math.max(computedSpeedKmh, curr.speedKmh || 0);

      // Slow-vehicle / bike / scooter heuristic:
      // Moving steadily > 14 km/h for >= 4s with near-zero steps AND device reports step sensor present
      if (
        curr.hasStepSensor !== false &&
        dtSec >= 4 &&
        geoDelta >= 15 &&
        speed >= 14 &&
        stepDelta <= 1
      ) {
        vehicleIntervals++;
      }

      // Stationary shaking / synthetic gyroscope vs step inconsistency
      if (
        curr.hasGyroSensor === true &&
        typeof curr.gyroMagnitude === 'number' &&
        curr.gyroMagnitude > 4.5 &&
        curr.accelerationMagnitude > 14 &&
        geoDelta < 2 &&
        stepDelta >= 10
      ) {
        gyroMismatchCount++;
      }

      // Artificial repeated delta pattern detection (identical distance & dt repeated)
      if (
        dtSec >= 1 &&
        geoDelta > 5 &&
        Math.abs(geoDelta - lastDeltaDist) < 0.05 &&
        Math.abs(dtSec - lastDeltaTime) < 0.05
      ) {
        repeatedPatternCount++;
      }
      lastDeltaDist = geoDelta;
      lastDeltaTime = dtSec;
    }

    const lastTs = (points[points.length - 1]?.recordedAt ?? new Date()).toISOString();

    if (vehicleIntervals >= 2) {
      extraEvents.push({
        code: 'VEHICLE_MOTION_PATTERN',
        points: 35,
        timestamp: lastTs,
        message: 'Sustained speed with minimal step cadence suggests assisted or vehicle movement.',
        metadata: { intervals: vehicleIntervals },
      });
    }

    if (gyroMismatchCount >= 2) {
      extraEvents.push({
        code: 'GYRO_CADENCE_MISMATCH',
        points: 25,
        timestamp: lastTs,
        message: 'High rotational/accelerometer activity without geographic displacement.',
        metadata: { occurrences: gyroMismatchCount },
      });
    }

    if (repeatedPatternCount >= 4) {
      extraEvents.push({
        code: 'REPEATED_PATTERN_DETECTED',
        points: 30,
        timestamp: lastTs,
        message: 'Repeated synthetic movement intervals detected across telemetry samples.',
        metadata: { repeats: repeatedPatternCount },
      });
    }

    if (duplicateCount >= 2) {
      extraEvents.push({
        code: 'REPLAY_SUSPECTED',
        points: 25,
        timestamp: lastTs,
        message: 'Duplicate replayed telemetry samples detected.',
        metadata: { duplicates: duplicateCount },
      });
    }

    const allEvents = [...base.events, ...extraEvents];
    const totalScore = allEvents.reduce((sum, e) => sum + e.points, 0);
    const riskLevel = this.decideRiskLevel(totalScore, base.mockLocationDetected);
    const decision = this.decideStatus(totalScore, base.mockLocationDetected);
    const disqualified = riskLevel === AntiCheatRiskLevel.DISQUALIFIED;
    const shouldCountTowardStats =
      riskLevel === AntiCheatRiskLevel.NORMAL ||
      riskLevel === AntiCheatRiskLevel.SUSPICIOUS;

    const qualityPenalty =
      points.length > 0 ? Math.min(60, (poorAccuracyCount / points.length) * 60) : 20;
    const trackingQuality = Number(Math.max(10, 100 - qualityPenalty).toFixed(1));
    const confidence = Number(
      Math.min(0.99, Math.max(0.2, points.length / 20)).toFixed(2),
    );

    const disqualificationReason = disqualified
      ? base.mockLocationDetected
        ? 'Simulated location signal detected during the race.'
        : 'Movement telemetry failed fair-play verification checks.'
      : null;

    const evidenceSummary =
      allEvents.length === 0
        ? 'All movement and GPS signals are consistent with natural walking or running.'
        : `${allEvents.map((e) => e.code).join(', ')} (score=${totalScore}, samples=${points.length})`;

    return {
      ...base,
      suspicionScore: totalScore,
      decision,
      riskLevel,
      confidence,
      disqualified,
      disqualificationReason,
      shouldCountTowardStats,
      events: allEvents,
      trackingQuality,
      evidenceSummary,
    };
  }

  /**
   * Computes authoritative race distance strictly from server-validated Haversine
   * segments, applying accuracy-aware stationary deadband filtering and rejecting
   * mock locations, poor accuracy fixes, duplicate coords/timestamps, and GPS jumps.
   */
  computeVerifiedDistanceMeters(rawPoints: RawTelemetryPoint[]): {
    verifiedDistanceMeters: number;
    acceptedSegments: number;
    rejectedSegments: number;
    rejectedReasons: Record<string, number>;
  } {
    const points = [...rawPoints].sort(
      (a, b) =>
        a.recordedAt.getTime() - b.recordedAt.getTime() ||
        (a.sequence ?? 0) - (b.sequence ?? 0),
    );
    const rejectedReasons: Record<string, number> = {};
    const recordReject = (reason: string) => {
      rejectedReasons[reason] = (rejectedReasons[reason] ?? 0) + 1;
    };

    let anchor: RawTelemetryPoint | null = null;
    let pendingJumpCandidate: RawTelemetryPoint | null = null;
    let pendingMoveCandidate: RawTelemetryPoint | null = null;
    let totalMeters = 0;
    let acceptedSegments = 0;
    let rejectedSegments = 0;

    for (const curr of points) {
      const suspiciousProvider = curr.provider?.toLowerCase().includes('mock') ?? false;
      if (curr.mockLocation || suspiciousProvider) {
        rejectedSegments++;
        recordReject('mock_location');
        continue;
      }
      if (
        !Number.isFinite(curr.latitude) ||
        !Number.isFinite(curr.longitude) ||
        curr.latitude < -90 ||
        curr.latitude > 90 ||
        curr.longitude < -180 ||
        curr.longitude > 180
      ) {
        rejectedSegments++;
        recordReject('invalid_coordinates');
        continue;
      }
      if (
        !Number.isFinite(curr.accuracy) ||
        curr.accuracy <= 0 ||
        curr.accuracy > AntiCheatService.MAX_USABLE_ACCURACY_METERS
      ) {
        rejectedSegments++;
        recordReject('poor_accuracy');
        continue;
      }

      if (!anchor) {
        anchor = curr;
        continue;
      }

      const dtMs = curr.recordedAt.getTime() - anchor.recordedAt.getTime();
      if (dtMs <= 0) {
        rejectedSegments++;
        recordReject('duplicate_or_out_of_order_timestamp');
        continue;
      }

      const geoDelta = haversineMeters(
        anchor.latitude,
        anchor.longitude,
        curr.latitude,
        curr.longitude,
      );
      if (!Number.isFinite(geoDelta)) {
        rejectedSegments++;
        recordReject('invalid_distance');
        continue;
      }
      if (geoDelta <= AntiCheatService.DUPLICATE_COORD_EPSILON_METERS) {
        pendingMoveCandidate = null;
        rejectedSegments++;
        recordReject('duplicate_coordinates');
        continue;
      }

      const dtSec = dtMs / 1000;
      const impliedSpeedKmh = dtSec > 0 ? (geoDelta / dtSec) * 3.6 : Infinity;

      // Reject teleportation / GPS jump segments from credited distance.
      // Preserve anchor on isolated spikes so returning to the real path never credits
      // fake distance; relocate anchor only after 2 consecutive agreeing fixes (<= 35m)
      // or after a long outage (>= 20s).
      const isJump =
        (dtSec < AntiCheatService.GPS_JUMP_MAX_SECONDS &&
          geoDelta > AntiCheatService.GPS_JUMP_DISTANCE_METERS) ||
        (geoDelta > 180 && dtSec <= 6) ||
        (geoDelta > 350 && dtSec <= 15) ||
        (impliedSpeedKmh > 65 && geoDelta > 20);
      if (isJump) {
        pendingMoveCandidate = null;
        rejectedSegments++;
        recordReject('gps_jump');
        const agreesWithPending =
          pendingJumpCandidate !== null &&
          haversineMeters(
            pendingJumpCandidate.latitude,
            pendingJumpCandidate.longitude,
            curr.latitude,
            curr.longitude,
          ) <= 35;
        if (agreesWithPending || dtSec >= 20) {
          anchor = curr;
          pendingJumpCandidate = null;
        } else {
          pendingJumpCandidate = curr;
        }
        continue;
      }
      pendingJumpCandidate = null;

      // Mirror CanonicalDistanceTracker.kt 1:1:
      // Time-windowed step-confirmed slow walk prevents 2 incidental steps over minutes
      // from unlocking indoor GPS drift while keeping genuine slow walking accurate.
      const hasStepSensor = curr.hasStepSensor !== false;
      const safeSpeedMps =
        Number.isFinite(curr.speedKmh) && curr.speedKmh >= 0 ? curr.speedKmh / 3.6 : 0;
      const stepDelta = Math.max(
        0,
        (Number.isFinite(curr.steps) ? curr.steps : 0) -
          (Number.isFinite(anchor.steps) ? anchor.steps : 0),
      );
      const maxAccuracy = Math.max(anchor.accuracy, curr.accuracy);
      const stepRatePerSec = stepDelta / dtSec;
      const hasPlausibleStepCadence =
        (stepDelta >= 2 && stepRatePerSec >= AntiCheatService.MIN_WALK_STEP_RATE_PER_SEC) ||
        (stepDelta >= 2 && dtSec <= AntiCheatService.STEP_BURST_MAX_SECONDS);
      const maxPlausibleStepDistance = Math.max(
        8.0,
        stepDelta * AntiCheatService.MAX_METERS_PER_STEP,
      );
      const stepConfirmedSlowWalk =
        hasStepSensor &&
        hasPlausibleStepCadence &&
        geoDelta >= AntiCheatService.MIN_STEP_CONFIRMED_METERS &&
        geoDelta <= maxPlausibleStepDistance;

      // Uncorroborated indoor stationary protection when device has a step sensor
      const isUncorroboratedStationary =
        hasStepSensor &&
        !stepConfirmedSlowWalk &&
        safeSpeedMps < AntiCheatService.MOVING_SPEED_MPS;

      const deadbandMeters = isUncorroboratedStationary
        ? Math.max(
            AntiCheatService.MIN_STATIONARY_UNCORROBORATED_DEADBAND_METERS,
            Math.min(
              AntiCheatService.MAX_STATIONARY_UNCORROBORATED_DEADBAND_METERS,
              maxAccuracy * AntiCheatService.UNCORROBORATED_ACCURACY_MULTIPLIER,
            ),
          )
        : Math.max(
            AntiCheatService.MIN_STATIONARY_DEADBAND_METERS,
            Math.min(
              AntiCheatService.MAX_STATIONARY_DEADBAND_METERS,
              maxAccuracy * AntiCheatService.DEFAULT_ACCURACY_MULTIPLIER,
            ),
          );

      if (geoDelta < deadbandMeters && !stepConfirmedSlowWalk) {
        pendingMoveCandidate = null;
        rejectedSegments++;
        recordReject('stationary_drift');
        continue;
      }

      // Hold-and-confirm for isolated uncorroborated indoor spikes at stationary/low speed:
      // prevents A -> B (+15m bounce, 0 steps) -> A from crediting fake distance.
      if (isUncorroboratedStationary) {
        const confirmedBySecondFix =
          pendingMoveCandidate !== null &&
          pendingMoveCandidate.recordedAt.getTime() < curr.recordedAt.getTime() &&
          haversineMeters(
            pendingMoveCandidate.latitude,
            pendingMoveCandidate.longitude,
            curr.latitude,
            curr.longitude,
          ) <= Math.max(10.0, maxAccuracy * 0.75) &&
          haversineMeters(
            anchor.latitude,
            anchor.longitude,
            curr.latitude,
            curr.longitude,
          ) >= deadbandMeters;
        if (!confirmedBySecondFix) {
          pendingMoveCandidate = curr;
          rejectedSegments++;
          recordReject('unconfirmed_stationary_bounce');
          continue;
        }
      }
      pendingMoveCandidate = null;

      totalMeters += geoDelta;
      acceptedSegments++;
      anchor = curr;
    }

    return {
      verifiedDistanceMeters: totalMeters,
      acceptedSegments,
      rejectedSegments,
      rejectedReasons,
    };
  }
}

import { Injectable, Logger } from '@nestjs/common';
import { AntiCheatDecision, RaceType } from '@prisma/client';
import { haversineMeters } from '../common/utils/geo.util';
import {
  AntiCheatEvaluationResult,
  EvaluateRaceOptions,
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

  /**
   * Maps a cumulative suspicion score (+ mock location flag) to a final decision.
   */
  decideStatus(
    totalScore: number,
    mockLocationDetected: boolean,
  ): AntiCheatDecision {
    if (mockLocationDetected || totalScore >= 100) {
      return AntiCheatDecision.INVALIDATED;
    }
    if (totalScore >= 70) {
      return AntiCheatDecision.NEEDS_REVIEW;
    }
    if (totalScore >= 35) {
      return AntiCheatDecision.VALID_BUT_FLAGGED;
    }
    return AntiCheatDecision.VALID;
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

    if (previous) {
      if (current.recordedAt.getTime() < previous.recordedAt.getTime()) {
        return {
          valid: false,
          reason: 'Progress point timestamp must not be earlier than the previous update.',
          quickEvents,
        };
      }
      if (current.distanceMeters + 5 < previous.distanceMeters) {
        return {
          valid: false,
          reason: 'Reported cumulative distance cannot decrease significantly.',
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
      (a, b) => a.recordedAt.getTime() - b.recordedAt.getTime(),
    );

    const events: SuspicionEvent[] = [];
    let mockLocationDetected = false;
    let speedWarnCount = 0;
    let speedExtremeCount = 0;
    let shakeFreqFlagged = false;
    let highAccelNoStepsCount = 0;
    let signalLossCount = 0;
    let pauseFlagged = false;
    let poorAccuracyPoints = 0;

    // Track stationary window for Sprint abnormal pause detection
    let stationaryStartMs: number | null = null;
    let stationaryAnchorDistance = 0;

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
        stationaryAnchorDistance = curr.distanceMeters;
        continue;
      }

      const prev = points[i - 1];
      const timeDiffSec = (curr.recordedAt.getTime() - prev.recordedAt.getTime()) / 1000;
      const geoDeltaMeters = haversineMeters(
        prev.latitude,
        prev.longitude,
        curr.latitude,
        curr.longitude,
      );
      const stepDelta = Math.max(0, curr.steps - prev.steps);
      const reportedDistDelta = Math.max(0, curr.distanceMeters - prev.distanceMeters);

      // 2. GPS Jump Detection: > 40 meters in less than 3 seconds -> +25 per jump
      if (
        timeDiffSec > 0 &&
        timeDiffSec < AntiCheatService.GPS_JUMP_MAX_SECONDS &&
        geoDeltaMeters > AntiCheatService.GPS_JUMP_DISTANCE_METERS
      ) {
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
      if (timeDiffSec > AntiCheatService.SIGNAL_LOSS_SECONDS && signalLossCount < 2) {
        signalLossCount++;
        events.push({
          code: 'GPS_SIGNAL_LOSS',
          points: 15,
          timestamp: tsIso,
          message: `No GPS update for ${Math.round(timeDiffSec)} seconds during active race.`,
          metadata: { gap_seconds: Math.round(timeDiffSec) },
        });
      }

      // 6b. Abnormal long stationary pause in Sprint races (+12)
      if (options.raceType === RaceType.sprint && !pauseFlagged) {
        if (curr.distanceMeters - stationaryAnchorDistance >= 5) {
          stationaryStartMs = curr.recordedAt.getTime();
          stationaryAnchorDistance = curr.distanceMeters;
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

    // Aggregate verified distance, steps, and calories from latest telemetry point (or fallback)
    const lastPoint = points.length > 0 ? points[points.length - 1] : null;
    const verifiedDistanceMeters = lastPoint
      ? lastPoint.distanceMeters
      : (options.fallbackDistanceMeters ?? 0);
    const verifiedSteps = lastPoint
      ? lastPoint.steps
      : (options.fallbackSteps ?? 0);
    const verifiedCalories = lastPoint
      ? lastPoint.calories
      : (options.fallbackCalories ?? 0);

    // 4. Step-to-Distance Mismatch (> 40% -> +30)
    const expectedDistance = verifiedSteps * AntiCheatService.AVG_STEP_LENGTH_METERS;
    if (verifiedDistanceMeters >= 100) {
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
    } else if (verifiedSteps >= 400 && verifiedDistanceMeters < 50) {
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
}

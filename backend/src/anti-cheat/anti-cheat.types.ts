import {
  AntiCheatDecision,
  AntiCheatRiskLevel,
  RaceType,
} from '@prisma/client';

export type AntiCheatEventCode =
  | 'MOCK_LOCATION'
  | 'GPS_JUMP'
  | 'SPEED_UNREALISTIC'
  | 'SPEED_EXTREME'
  | 'STEP_DISTANCE_MISMATCH'
  | 'UNNATURAL_SHAKING_FREQ'
  | 'HIGH_ACCEL_NO_STEPS'
  | 'GPS_SIGNAL_LOSS'
  | 'ABNORMAL_PAUSE'
  | 'POOR_GPS_ACCURACY'
  | 'INVALID_COORDINATES'
  | 'FUTURE_TIMESTAMP'
  | 'DUPLICATE_SAMPLE'
  | 'OUT_OF_ORDER_SEQUENCE'
  | 'VEHICLE_MOTION_PATTERN'
  | 'GYRO_CADENCE_MISMATCH'
  | 'REPEATED_PATTERN_DETECTED'
  | 'REPLAY_SUSPECTED';

export interface SuspicionEvent {
  code: AntiCheatEventCode;
  points: number;
  timestamp: string;
  message: string;
  metadata?: Record<string, number | string | boolean>;
}

export interface RawTelemetryPoint {
  recordedAt: Date;
  latitude: number;
  longitude: number;
  accuracy: number;
  distanceMeters: number;
  steps: number;
  calories: number;
  speedKmh: number;
  accelerationMagnitude: number;
  accelerometerFreqHz?: number | null;
  gyroMagnitude?: number | null;
  activityType?: string | null;
  sequence?: number | null;
  sampleHash?: string | null;
  hasStepSensor?: boolean | null;
  hasGyroSensor?: boolean | null;
  mockLocation: boolean;
  provider: string;
}

export interface AntiCheatEvaluationResult {
  suspicionScore: number;
  decision: AntiCheatDecision;
  mockLocationDetected: boolean;
  shouldCountTowardStats: boolean;
  events: SuspicionEvent[];
  verifiedDistanceMeters: number;
  verifiedSteps: number;
  verifiedCalories: number;
}

export interface MultiplayerAntiCheatResult extends AntiCheatEvaluationResult {
  riskLevel: AntiCheatRiskLevel;
  confidence: number;
  disqualified: boolean;
  disqualificationReason: string | null;
  trackingQuality: number;
  evidenceSummary: string;
}

export interface EvaluateRaceOptions {
  raceType: RaceType;
  durationMinutes: number;
  startTime?: Date | null;
  fallbackDistanceMeters?: number;
  fallbackSteps?: number;
  fallbackCalories?: number;
}

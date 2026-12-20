import { AntiCheatDecision, RaceType } from '@prisma/client';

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
  | 'POOR_GPS_ACCURACY';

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

export interface EvaluateRaceOptions {
  raceType: RaceType;
  durationMinutes: number;
  startTime?: Date | null;
  fallbackDistanceMeters?: number;
  fallbackSteps?: number;
  fallbackCalories?: number;
}

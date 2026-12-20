import * as crypto from 'crypto';

export interface AppEnvConfig {
  NODE_ENV: string;
  PORT: number;
  API_PREFIX: string;
  CORS_ORIGINS: string;
  DATABASE_URL: string;
  REDIS_URL: string;
  JWT_ACCESS_SECRET: string;
  JWT_REFRESH_SECRET: string;
  JWT_ACCESS_EXPIRES_IN: string;
  JWT_REFRESH_EXPIRES_IN: string;
  THROTTLE_TTL_SECONDS: number;
  THROTTLE_LIMIT: number;
  RAW_POINT_RETENTION_DAYS: number;
  FIREBASE_PROJECT_ID: string;
  FIREBASE_CLIENT_EMAIL: string;
  FIREBASE_PRIVATE_KEY: string;
  LIVEKIT_URL: string;
  LIVEKIT_API_KEY: string;
  LIVEKIT_API_SECRET: string;
}

// Ephemeral in-memory fallback secrets strictly for local non-production dev/test
const devAccessSecretFallback = crypto.randomBytes(32).toString('hex');
const devRefreshSecretFallback = crypto.randomBytes(32).toString('hex');

export function validateEnv(config: Record<string, unknown>): AppEnvConfig {
  const nodeEnv = String(config.NODE_ENV ?? 'development');
  const isProd = nodeEnv === 'production';

  const databaseUrl = String(config.DATABASE_URL ?? '');
  if (!databaseUrl) {
    throw new Error('DATABASE_URL environment variable is required.');
  }

  let jwtAccessSecret = String(config.JWT_ACCESS_SECRET ?? '').trim();
  let jwtRefreshSecret = String(config.JWT_REFRESH_SECRET ?? '').trim();

  if (isProd) {
    if (!jwtAccessSecret || jwtAccessSecret.length < 32) {
      throw new Error(
        'JWT_ACCESS_SECRET must be set (minimum 32 characters) in production.',
      );
    }
    if (!jwtRefreshSecret || jwtRefreshSecret.length < 32) {
      throw new Error(
        'JWT_REFRESH_SECRET must be set (minimum 32 characters) in production.',
      );
    }
    if (jwtAccessSecret === jwtRefreshSecret) {
      throw new Error(
        'JWT_ACCESS_SECRET and JWT_REFRESH_SECRET must be distinct values.',
      );
    }
  } else {
    if (!jwtAccessSecret) jwtAccessSecret = devAccessSecretFallback;
    if (!jwtRefreshSecret) jwtRefreshSecret = devRefreshSecretFallback;
  }

  const port = Number(config.PORT ?? 3000);
  const throttleTtlSeconds = Number(config.THROTTLE_TTL_SECONDS ?? 60);
  const throttleLimit = Number(config.THROTTLE_LIMIT ?? 120);
  const retentionDays = Number(config.RAW_POINT_RETENTION_DAYS ?? 14);

  return {
    NODE_ENV: nodeEnv,
    PORT: Number.isFinite(port) && port > 0 ? port : 3000,
    API_PREFIX: String(config.API_PREFIX ?? 'api/v1').replace(/^\/+|\/+$/g, ''),
    CORS_ORIGINS: String(config.CORS_ORIGINS ?? 'http://localhost:3000'),
    DATABASE_URL: databaseUrl,
    REDIS_URL: String(config.REDIS_URL ?? 'redis://localhost:6379'),
    JWT_ACCESS_SECRET: jwtAccessSecret,
    JWT_REFRESH_SECRET: jwtRefreshSecret,
    JWT_ACCESS_EXPIRES_IN: String(config.JWT_ACCESS_EXPIRES_IN ?? '15m'),
    JWT_REFRESH_EXPIRES_IN: String(config.JWT_REFRESH_EXPIRES_IN ?? '30d'),
    THROTTLE_TTL_SECONDS: Number.isFinite(throttleTtlSeconds) ? throttleTtlSeconds : 60,
    THROTTLE_LIMIT: Number.isFinite(throttleLimit) ? throttleLimit : 120,
    RAW_POINT_RETENTION_DAYS:
      Number.isFinite(retentionDays) && retentionDays >= 7 ? retentionDays : 14,
    FIREBASE_PROJECT_ID: String(config.FIREBASE_PROJECT_ID ?? '').trim(),
    FIREBASE_CLIENT_EMAIL: String(config.FIREBASE_CLIENT_EMAIL ?? '').trim(),
    FIREBASE_PRIVATE_KEY: String(config.FIREBASE_PRIVATE_KEY ?? ''),
    LIVEKIT_URL: String(config.LIVEKIT_URL ?? '').trim(),
    LIVEKIT_API_KEY: String(config.LIVEKIT_API_KEY ?? '').trim(),
    LIVEKIT_API_SECRET: String(config.LIVEKIT_API_SECRET ?? '').trim(),
  };
}

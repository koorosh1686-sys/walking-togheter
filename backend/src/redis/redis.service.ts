import { Injectable, Logger, OnModuleDestroy, OnModuleInit } from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import Redis from 'ioredis';

@Injectable()
export class RedisService implements OnModuleInit, OnModuleDestroy {
  private readonly logger = new Logger(RedisService.name);
  private client: Redis | null = null;
  private isConnected = false;

  constructor(private readonly configService: ConfigService) {}

  async onModuleInit() {
    const redisUrl =
      this.configService.get<string>('REDIS_URL') ?? 'redis://localhost:6379';
    try {
      this.client = new Redis(redisUrl, {
        maxRetriesPerRequest: 2,
        lazyConnect: true,
        retryStrategy: (times) => Math.min(times * 500, 5000),
      });

      this.client.on('connect', () => {
        this.isConnected = true;
        this.logger.log('Connected to Redis');
      });

      this.client.on('error', (err) => {
        this.isConnected = false;
        this.logger.warn(`Redis connection warning: ${err.message}`);
      });

      await this.client.connect();
    } catch (err) {
      this.isConnected = false;
      const msg = err instanceof Error ? err.message : String(err);
      this.logger.warn(`Redis unavailable at startup (${msg}); cache degraded gracefully.`);
    }
  }

  async onModuleDestroy() {
    if (this.client) {
      await this.client.quit().catch(() => undefined);
    }
  }

  async ping(): Promise<boolean> {
    if (!this.client || !this.isConnected) return false;
    try {
      const res = await this.client.ping();
      return res === 'PONG';
    } catch {
      return false;
    }
  }

  async getJson<T>(key: string): Promise<T | null> {
    if (!this.client || !this.isConnected) return null;
    try {
      const raw = await this.client.get(key);
      return raw ? (JSON.parse(raw) as T) : null;
    } catch {
      return null;
    }
  }

  async setJson(key: string, value: unknown, ttlSeconds: number): Promise<void> {
    if (!this.client || !this.isConnected) return;
    try {
      await this.client.set(key, JSON.stringify(value), 'EX', ttlSeconds);
    } catch {
      // Non-fatal cache write failure
    }
  }

  async deleteByPrefix(prefix: string): Promise<void> {
    if (!this.client || !this.isConnected) return;
    try {
      let cursor = '0';
      do {
        const [nextCursor, keys] = await this.client.scan(
          cursor,
          'MATCH',
          `${prefix}*`,
          'COUNT',
          100,
        );
        cursor = nextCursor;
        if (keys.length > 0) {
          await this.client.del(...keys);
        }
      } while (cursor !== '0');
    } catch {
      // Non-fatal invalidation failure
    }
  }

  async del(key: string): Promise<void> {
    if (!this.client || !this.isConnected) return;
    try {
      await this.client.del(key);
    } catch {
      // Non-fatal delete failure
    }
  }

  async acquireLock(lockKey: string, ttlSeconds: number): Promise<boolean> {
    if (!this.client || !this.isConnected) {
      // In single-instance degraded mode without Redis, allow execution and rely on DB atomic guards
      return true;
    }
    try {
      const result = await this.client.set(lockKey, '1', 'EX', ttlSeconds, 'NX');
      return result === 'OK';
    } catch {
      return true;
    }
  }

  async releaseLock(lockKey: string): Promise<void> {
    await this.del(lockKey);
  }

  async publish(channel: string, payload: unknown): Promise<void> {
    if (!this.client || !this.isConnected) return;
    try {
      await this.client.publish(channel, JSON.stringify(payload));
    } catch {
      // Non-fatal pub/sub publish failure
    }
  }

  private readonly fallbackSets = new Map<string, Set<string>>();

  async sadd(key: string, member: string): Promise<number> {
    if (this.client && this.isConnected) {
      try {
        return await this.client.sadd(key, member);
      } catch {
        // Fall through to in-memory fallback
      }
    }
    let set = this.fallbackSets.get(key);
    if (!set) {
      set = new Set<string>();
      this.fallbackSets.set(key, set);
    }
    const before = set.size;
    set.add(member);
    return set.size - before;
  }

  async srem(key: string, member: string): Promise<number> {
    if (this.client && this.isConnected) {
      try {
        return await this.client.srem(key, member);
      } catch {
        // Fall through to in-memory fallback
      }
    }
    const set = this.fallbackSets.get(key);
    if (!set) return 0;
    const removed = set.delete(member) ? 1 : 0;
    if (set.size === 0) {
      this.fallbackSets.delete(key);
    }
    return removed;
  }

  async scard(key: string): Promise<number> {
    if (this.client && this.isConnected) {
      try {
        return await this.client.scard(key);
      } catch {
        // Fall through to in-memory fallback
      }
    }
    return this.fallbackSets.get(key)?.size ?? 0;
  }

  async smembers(key: string): Promise<string[]> {
    if (this.client && this.isConnected) {
      try {
        return await this.client.smembers(key);
      } catch {
        // Fall through to in-memory fallback
      }
    }
    return Array.from(this.fallbackSets.get(key) ?? []);
  }

  async expire(key: string, ttlSeconds: number): Promise<void> {
    if (this.client && this.isConnected) {
      try {
        await this.client.expire(key, ttlSeconds);
      } catch {
        // Non-fatal expire failure
      }
    }
  }
}

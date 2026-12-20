import { Injectable } from '@nestjs/common';
import { AntiCheatDecision, RaceStatus } from '@prisma/client';
import { PaginatedResponse } from '../common/dto/pagination.dto';
import { calculateLevel } from '../common/utils/level.util';
import { PrismaService } from '../prisma/prisma.service';
import { RedisService } from '../redis/redis.service';
import {
  LeaderboardPeriod,
  LeaderboardQueryDto,
} from './dto/leaderboards.dto';

export type LeaderboardSortMetric = 'distance' | 'wins' | 'level';

export interface LeaderboardRow {
  rank: number;
  user_id: string;
  display_name: string;
  avatar_url: string | null;
  total_distance_meters: number;
  total_distance_km: number;
  total_wins: number;
  level: number;
}

@Injectable()
export class LeaderboardsService {
  private readonly cacheTtlSeconds = 60;

  constructor(
    private readonly prisma: PrismaService,
    private readonly redis: RedisService,
  ) {}

  async getLeaderboard(
    metric: LeaderboardSortMetric,
    query: LeaderboardQueryDto,
  ): Promise<PaginatedResponse<LeaderboardRow>> {
    const cacheKey = `leaderboards:${metric}:${query.period}:p${query.page}:l${query.limit}`;
    const cached =
      await this.redis.getJson<PaginatedResponse<LeaderboardRow>>(cacheKey);
    if (cached) return cached;

    const result =
      query.period === LeaderboardPeriod.ALL_TIME
        ? await this.getAllTimeLeaderboard(metric, query)
        : await this.getPeriodLeaderboard(metric, query);

    await this.redis.setJson(cacheKey, result, this.cacheTtlSeconds);
    return result;
  }

  private async getAllTimeLeaderboard(
    metric: LeaderboardSortMetric,
    query: LeaderboardQueryDto,
  ): Promise<PaginatedResponse<LeaderboardRow>> {
    const skip = (query.page - 1) * query.limit;
    const where = { isGuest: false };

    const orderBy =
      metric === 'wins'
        ? [{ totalWins: 'desc' as const }, { totalDistanceMeters: 'desc' as const }]
        : metric === 'level'
          ? [{ level: 'desc' as const }, { totalDistanceMeters: 'desc' as const }]
          : [{ totalDistanceMeters: 'desc' as const }];

    const [users, total] = await Promise.all([
      this.prisma.user.findMany({
        where,
        select: {
          id: true,
          displayName: true,
          avatarUrl: true,
          totalDistanceMeters: true,
          totalWins: true,
          level: true,
        },
        orderBy,
        skip,
        take: query.limit,
      }),
      this.prisma.user.count({ where }),
    ]);

    const items: LeaderboardRow[] = users.map((u, idx) => ({
      rank: skip + idx + 1,
      user_id: u.id,
      display_name: u.displayName,
      avatar_url: u.avatarUrl,
      total_distance_meters: Number(u.totalDistanceMeters.toFixed(1)),
      total_distance_km: Number((u.totalDistanceMeters / 1000).toFixed(2)),
      total_wins: u.totalWins,
      level: u.level,
    }));

    const totalPages = Math.max(1, Math.ceil(total / query.limit));
    return {
      items,
      meta: {
        page: query.page,
        limit: query.limit,
        total,
        totalPages,
        hasNext: query.page < totalPages,
        hasPrev: query.page > 1,
      },
    };
  }

  private async getPeriodLeaderboard(
    metric: LeaderboardSortMetric,
    query: LeaderboardQueryDto,
  ): Promise<PaginatedResponse<LeaderboardRow>> {
    const days = query.period === LeaderboardPeriod.WEEKLY ? 7 : 30;
    const since = new Date(Date.now() - days * 24 * 60 * 60 * 1000);

    const eligibleDecisions = new Set<AntiCheatDecision>([
      AntiCheatDecision.VALID,
      AntiCheatDecision.VALID_BUT_FLAGGED,
    ]);

    const races = await this.prisma.race.findMany({
      where: {
        status: RaceStatus.finished,
        statsApplied: true,
        endTime: { gte: since },
      },
      include: {
        creator: {
          select: { id: true, displayName: true, avatarUrl: true, isGuest: true, level: true },
        },
        opponent: {
          select: { id: true, displayName: true, avatarUrl: true, isGuest: true, level: true },
        },
      },
    });

    const statsMap = new Map<
      string,
      {
        userId: string;
        displayName: string;
        avatarUrl: string | null;
        distanceMeters: number;
        wins: number;
        level: number;
      }
    >();

    for (const race of races) {
      if (
        !race.creator.isGuest &&
        race.creatorAntiCheatDecision &&
        eligibleDecisions.has(race.creatorAntiCheatDecision)
      ) {
        const entry = statsMap.get(race.creatorId) ?? {
          userId: race.creatorId,
          displayName: race.creator.displayName,
          avatarUrl: race.creator.avatarUrl,
          distanceMeters: 0,
          wins: 0,
          level: race.creator.level,
        };
        entry.distanceMeters += race.creatorDistanceMeters;
        if (race.winnerId === race.creatorId) entry.wins += 1;
        statsMap.set(race.creatorId, entry);
      }

      if (
        race.opponent &&
        !race.opponent.isGuest &&
        race.opponentAntiCheatDecision &&
        eligibleDecisions.has(race.opponentAntiCheatDecision)
      ) {
        const entry = statsMap.get(race.opponent.id) ?? {
          userId: race.opponent.id,
          displayName: race.opponent.displayName,
          avatarUrl: race.opponent.avatarUrl,
          distanceMeters: 0,
          wins: 0,
          level: race.opponent.level,
        };
        entry.distanceMeters += race.opponentDistanceMeters;
        if (race.winnerId === race.opponent.id) entry.wins += 1;
        statsMap.set(race.opponent.id, entry);
      }
    }

    const sorted = Array.from(statsMap.values()).sort((a, b) => {
      if (metric === 'wins') {
        return b.wins - a.wins || b.distanceMeters - a.distanceMeters;
      }
      if (metric === 'level') {
        return b.level - a.level || b.distanceMeters - a.distanceMeters;
      }
      return b.distanceMeters - a.distanceMeters;
    });

    const total = sorted.length;
    const skip = (query.page - 1) * query.limit;
    const sliced = sorted.slice(skip, skip + query.limit);

    const items: LeaderboardRow[] = sliced.map((u, idx) => ({
      rank: skip + idx + 1,
      user_id: u.userId,
      display_name: u.displayName,
      avatar_url: u.avatarUrl,
      total_distance_meters: Number(u.distanceMeters.toFixed(1)),
      total_distance_km: Number((u.distanceMeters / 1000).toFixed(2)),
      total_wins: u.wins,
      level: calculateLevel(u.distanceMeters),
    }));

    const totalPages = Math.max(1, Math.ceil(total / query.limit));
    return {
      items,
      meta: {
        page: query.page,
        limit: query.limit,
        total,
        totalPages,
        hasNext: query.page < totalPages,
        hasPrev: query.page > 1,
      },
    };
  }
}

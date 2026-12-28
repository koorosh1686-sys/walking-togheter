import { Injectable } from '@nestjs/common';
import {
  AntiCheatDecision,
  AntiCheatRiskLevel,
  RaceRoomStatus,
  RaceStatus,
} from '@prisma/client';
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
  total_distance_meters: number;
  total_distance_km: number;
  total_wins: number;
  level: number;
}

interface PeriodAccumulator {
  userId: string;
  displayName: string;
  distanceMeters: number;
  wins: number;
}

const ELIGIBLE_LEGACY_DECISIONS = new Set<AntiCheatDecision>([
  AntiCheatDecision.VALID,
  AntiCheatDecision.VALID_BUT_FLAGGED,
]);

const ELIGIBLE_MULTIPLAYER_RISK_LEVELS = new Set<AntiCheatRiskLevel>([
  AntiCheatRiskLevel.NORMAL,
  AntiCheatRiskLevel.SUSPICIOUS,
]);

const ELIGIBLE_MULTIPLAYER_RISK_LEVEL_LIST: AntiCheatRiskLevel[] = [
  AntiCheatRiskLevel.NORMAL,
  AntiCheatRiskLevel.SUSPICIOUS,
];

const MS_PER_DAY = 24 * 60 * 60 * 1000;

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

  private getPeriodWindow(
    period: LeaderboardPeriod,
    now: Date = new Date(),
  ): { since: Date; until: Date } {
    const until = new Date(now.getTime());
    const days = period === LeaderboardPeriod.WEEKLY ? 7 : 30;
    const since = new Date(until.getTime() - days * MS_PER_DAY);
    return { since, until };
  }

  private isWithinWindow(
    timestamp: Date | null | undefined,
    since: Date,
    until: Date,
  ): timestamp is Date {
    if (!timestamp) return false;
    const ms = timestamp.getTime();
    return ms >= since.getTime() && ms <= until.getTime();
  }

  private addContribution(
    statsMap: Map<string, PeriodAccumulator>,
    userId: string,
    displayName: string,
    distanceMeters: number,
    isWin: boolean,
  ): void {
    const entry = statsMap.get(userId) ?? {
      userId,
      displayName,
      distanceMeters: 0,
      wins: 0,
    };
    entry.distanceMeters += Math.max(0, distanceMeters);
    if (isWin) entry.wins += 1;
    statsMap.set(userId, entry);
  }

  private async getAllTimeLeaderboard(
    metric: LeaderboardSortMetric,
    query: LeaderboardQueryDto,
  ): Promise<PaginatedResponse<LeaderboardRow>> {
    const skip = (query.page - 1) * query.limit;
    const where = { isGuest: false };

    const orderBy =
      metric === 'wins'
        ? [
            { totalWins: 'desc' as const },
            { totalDistanceMeters: 'desc' as const },
            { id: 'asc' as const },
          ]
        : metric === 'level'
          ? [
              { level: 'desc' as const },
              { totalDistanceMeters: 'desc' as const },
              { totalWins: 'desc' as const },
              { id: 'asc' as const },
            ]
          : [
              { totalDistanceMeters: 'desc' as const },
              { totalWins: 'desc' as const },
              { id: 'asc' as const },
            ];

    const [users, total] = await Promise.all([
      this.prisma.user.findMany({
        where,
        select: {
          id: true,
          displayName: true,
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
    const { since, until } = this.getPeriodWindow(query.period);

    const [races, multiplayerResults] = await Promise.all([
      this.prisma.race.findMany({
        where: {
          status: RaceStatus.finished,
          statsApplied: true,
          endTime: { gte: since, lte: until },
        },
        include: {
          creator: {
            select: { id: true, displayName: true, isGuest: true },
          },
          opponent: {
            select: { id: true, displayName: true, isGuest: true },
          },
        },
      }),
      this.prisma.raceResult.findMany({
        where: {
          countedTowardStats: true,
          disqualified: false,
          antiCheatRiskLevel: { in: ELIGIBLE_MULTIPLAYER_RISK_LEVEL_LIST },
          completedAt: { gte: since, lte: until },
          room: {
            status: RaceRoomStatus.COMPLETED,
            statsApplied: true,
          },
        },
        include: {
          user: {
            select: { id: true, displayName: true, isGuest: true },
          },
          room: {
            select: {
              id: true,
              status: true,
              statsApplied: true,
              winnerId: true,
            },
          },
        },
      }),
    ]);

    const statsMap = new Map<string, PeriodAccumulator>();
    const seenLegacyEntries = new Set<string>();
    const seenMultiplayerEntries = new Set<string>();

    for (const race of races) {
      if (
        race.status !== RaceStatus.finished ||
        !race.statsApplied ||
        !this.isWithinWindow(race.endTime, since, until)
      ) {
        continue;
      }

      if (
        race.creator &&
        !race.creator.isGuest &&
        race.creatorAntiCheatDecision &&
        ELIGIBLE_LEGACY_DECISIONS.has(race.creatorAntiCheatDecision)
      ) {
        const key = `${race.id}:${race.creatorId}`;
        if (!seenLegacyEntries.has(key)) {
          seenLegacyEntries.add(key);
          this.addContribution(
            statsMap,
            race.creatorId,
            race.creator.displayName,
            race.creatorDistanceMeters,
            race.winnerId === race.creatorId,
          );
        }
      }

      if (
        race.opponent &&
        !race.opponent.isGuest &&
        race.opponentAntiCheatDecision &&
        ELIGIBLE_LEGACY_DECISIONS.has(race.opponentAntiCheatDecision)
      ) {
        const key = `${race.id}:${race.opponent.id}`;
        if (!seenLegacyEntries.has(key)) {
          seenLegacyEntries.add(key);
          this.addContribution(
            statsMap,
            race.opponent.id,
            race.opponent.displayName,
            race.opponentDistanceMeters,
            race.winnerId === race.opponent.id,
          );
        }
      }
    }

    for (const result of multiplayerResults) {
      if (
        !result.room ||
        result.room.status !== RaceRoomStatus.COMPLETED ||
        !result.room.statsApplied ||
        !result.countedTowardStats ||
        result.disqualified ||
        !ELIGIBLE_MULTIPLAYER_RISK_LEVELS.has(result.antiCheatRiskLevel) ||
        !this.isWithinWindow(result.completedAt, since, until) ||
        !result.user ||
        result.user.isGuest
      ) {
        continue;
      }

      const key = `${result.roomId}:${result.userId}`;
      if (seenMultiplayerEntries.has(key)) {
        continue;
      }
      seenMultiplayerEntries.add(key);

      this.addContribution(
        statsMap,
        result.userId,
        result.user.displayName,
        result.distanceMeters,
        result.room.winnerId === result.userId,
      );
    }

    const enriched = Array.from(statsMap.values()).map((entry) => ({
      ...entry,
      periodLevel: calculateLevel(entry.distanceMeters),
    }));

    enriched.sort((a, b) => {
      if (metric === 'wins') {
        return (
          b.wins - a.wins ||
          b.distanceMeters - a.distanceMeters ||
          a.userId.localeCompare(b.userId)
        );
      }
      if (metric === 'level') {
        return (
          b.periodLevel - a.periodLevel ||
          b.distanceMeters - a.distanceMeters ||
          b.wins - a.wins ||
          a.userId.localeCompare(b.userId)
        );
      }
      return (
        b.distanceMeters - a.distanceMeters ||
        b.wins - a.wins ||
        a.userId.localeCompare(b.userId)
      );
    });

    const total = enriched.length;
    const skip = (query.page - 1) * query.limit;
    const sliced = enriched.slice(skip, skip + query.limit);

    const items: LeaderboardRow[] = sliced.map((u, idx) => ({
      rank: skip + idx + 1,
      user_id: u.userId,
      display_name: u.displayName,
      total_distance_meters: Number(u.distanceMeters.toFixed(1)),
      total_distance_km: Number((u.distanceMeters / 1000).toFixed(2)),
      total_wins: u.wins,
      level: u.periodLevel,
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

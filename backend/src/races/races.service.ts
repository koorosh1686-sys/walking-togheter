import {
  BadRequestException,
  ConflictException,
  ForbiddenException,
  Injectable,
  Logger,
  NotFoundException,
} from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import {
  AntiCheatDecision,
  Prisma,
  Race,
  RaceStatus,
  RaceType,
  User,
} from '@prisma/client';
import { AntiCheatService } from '../anti-cheat/anti-cheat.service';
import { AntiCheatEvaluationResult } from '../anti-cheat/anti-cheat.types';
import { PaginatedResponse, PaginationQueryDto } from '../common/dto/pagination.dto';
import { generateShortCode } from '../common/utils/code-generator.util';
import { normalizeTimestampMs } from '../common/utils/geo.util';
import { calculateLevel } from '../common/utils/level.util';
import { FriendsService } from '../friends/friends.service';
import { PrismaService } from '../prisma/prisma.service';
import { RedisService } from '../redis/redis.service';
import { UsersService } from '../users/users.service';
import {
  ALLOWED_SPRINT_DURATIONS,
  CreateRaceDto,
  ENDURANCE_DURATION_MINUTES,
  ProgressUpdateDto,
  SubmitFinalResultDto,
  SyncCompletedRaceDto,
} from './dto/races.dto';

type RaceWithUsers = Race & { creator: User; opponent: User | null };

@Injectable()
export class RacesService {
  private readonly logger = new Logger(RacesService.name);
  private readonly retentionDays: number;

  constructor(
    private readonly prisma: PrismaService,
    private readonly redis: RedisService,
    private readonly configService: ConfigService,
    private readonly antiCheatService: AntiCheatService,
    private readonly usersService: UsersService,
    private readonly friendsService: FriendsService,
  ) {
    this.retentionDays =
      this.configService.get<number>('RAW_POINT_RETENTION_DAYS') ?? 14;
  }

  async createRace(
    creator: { id: string; isGuest: boolean },
    dto: CreateRaceDto,
  ) {
    // Guests may only create solo/friendly sessions
    if (
      creator.isGuest &&
      (dto.type === RaceType.sprint || dto.type === RaceType.endurance)
    ) {
      throw new ForbiddenException(
        'Guest accounts cannot create ranked Sprint or Endurance races. Please register an email account.',
      );
    }

    const durationMinutes = this.resolveDurationMinutes(
      dto.type,
      dto.duration_minutes,
    );

    if (dto.opponent_id) {
      if (dto.opponent_id === creator.id) {
        throw new BadRequestException('You cannot invite yourself to a race.');
      }
      if (dto.type === RaceType.solo) {
        throw new BadRequestException('Solo races cannot have an opponent.');
      }
      const opponent = await this.prisma.user.findUnique({
        where: { id: dto.opponent_id },
        select: { id: true, isGuest: true },
      });
      if (!opponent || opponent.isGuest) {
        throw new NotFoundException('Invited opponent was not found.');
      }
      if (await this.friendsService.isBlockedBetween(creator.id, dto.opponent_id)) {
        throw new ForbiddenException('You cannot invite this user to a race.');
      }
    }

    const isSoloImmediate = dto.type === RaceType.solo;
    if (isSoloImmediate) {
      await this.assertNoActiveRace(creator.id);
    }

    const nowUtc = new Date();
    const inviteCode =
      !isSoloImmediate && dto.generate_invite_code !== false
        ? await this.generateUniqueInviteCode()
        : null;

    const race = await this.prisma.race.create({
      data: {
        creatorId: creator.id,
        opponentId: isSoloImmediate ? null : (dto.opponent_id ?? null),
        type: dto.type,
        durationMinutes,
        status: isSoloImmediate ? RaceStatus.active : RaceStatus.waiting,
        isPublic: isSoloImmediate ? false : (dto.is_public ?? true),
        startTime: isSoloImmediate ? nowUtc : null,
        endTime:
          isSoloImmediate && durationMinutes > 0
            ? new Date(nowUtc.getTime() + durationMinutes * 60_000)
            : null,
        creatorReady: isSoloImmediate,
        opponentReady: false,
        inviteCode,
      },
      include: { creator: true, opponent: true },
    });

    if (isSoloImmediate) {
      await this.invalidateLiveRaceCache();
      await this.redis.publish('race:updates', {
        event: 'race_started',
        race_id: race.id,
      });
    }

    return this.formatRace(race);
  }

  async acceptInvitation(userId: string, raceId: string) {
    const race = await this.prisma.race.findUnique({
      where: { id: raceId },
      include: { creator: true, opponent: true },
    });

    if (!race) {
      throw new NotFoundException('Race not found.');
    }
    if (race.status !== RaceStatus.waiting) {
      throw new BadRequestException('This race is no longer accepting players.');
    }
    if (race.type === RaceType.solo) {
      throw new BadRequestException('Cannot join a solo race.');
    }
    if (race.creatorId === userId) {
      throw new BadRequestException('You are already the creator of this race.');
    }
    if (race.opponentId && race.opponentId !== userId) {
      throw new ForbiddenException('This race invitation belongs to another user.');
    }
    if (await this.friendsService.isBlockedBetween(userId, race.creatorId)) {
      throw new ForbiddenException('You cannot join this race.');
    }

    if (race.opponentId === null) {
      const claimed = await this.prisma.race.updateMany({
        where: {
          id: race.id,
          opponentId: null,
          status: RaceStatus.waiting,
        },
        data: { opponentId: userId },
      });
      if (claimed.count === 0) {
        throw new ConflictException('This race slot was already claimed by another player.');
      }
      const updated = await this.prisma.race.findUnique({
        where: { id: race.id },
        include: { creator: true, opponent: true },
      });
      if (!updated) {
        throw new NotFoundException('Race not found.');
      }
      return this.formatRace(updated);
    }

    const updated = await this.prisma.race.update({
      where: { id: race.id },
      data: { opponentId: userId },
      include: { creator: true, opponent: true },
    });

    return this.formatRace(updated);
  }

  async joinByInviteCode(userId: string, rawCode: string) {
    const code = rawCode.trim().toUpperCase();
    const race = await this.prisma.race.findUnique({
      where: { inviteCode: code },
    });
    if (!race) {
      throw new NotFoundException('Invalid or expired race invite code.');
    }
    return this.acceptInvitation(userId, race.id);
  }

  async markReady(userId: string, raceId: string) {
    const result = await this.prisma.$transaction(async (tx) => {
      const race = await tx.race.findUnique({
        where: { id: raceId },
        include: { creator: true, opponent: true },
      });

      if (!race) {
        throw new NotFoundException('Race not found.');
      }
      if (race.status !== RaceStatus.waiting) {
        throw new BadRequestException('Race is not in waiting status.');
      }
      const isCreator = race.creatorId === userId;
      const isOpponent = race.opponentId === userId;
      if (!isCreator && !isOpponent) {
        throw new ForbiddenException('You are not a participant in this race.');
      }

      const nextCreatorReady = isCreator ? true : race.creatorReady;
      const nextOpponentReady = isOpponent ? true : race.opponentReady;

      // Both players ready OR friendly solo without opponent starts immediately
      const shouldStart =
        (race.opponentId !== null && nextCreatorReady && nextOpponentReady) ||
        (race.type === RaceType.friendly && race.opponentId === null && nextCreatorReady);

      if (shouldStart) {
        // Ensure neither participant currently has another active race
        await this.assertNoActiveRace(race.creatorId, tx);
        if (race.opponentId) {
          await this.assertNoActiveRace(race.opponentId, tx);
        }
      }

      const startTime = shouldStart ? new Date() : null;
      const endTime =
        shouldStart && race.durationMinutes > 0
          ? new Date(startTime!.getTime() + race.durationMinutes * 60_000)
          : null;

      return tx.race.update({
        where: { id: race.id },
        data: {
          creatorReady: nextCreatorReady,
          opponentReady: nextOpponentReady,
          ...(shouldStart
            ? {
                status: RaceStatus.active,
                startTime,
                endTime,
              }
            : {}),
        },
        include: { creator: true, opponent: true },
      });
    });

    if (result.status === RaceStatus.active) {
      await this.invalidateLiveRaceCache();
      await this.redis.publish('race:updates', {
        event: 'race_started',
        race_id: result.id,
        start_time: result.startTime?.toISOString(),
        end_time: result.endTime?.toISOString(),
      });
    }

    return this.formatRace(result);
  }

  async cancelRace(userId: string, raceId: string) {
    const race = await this.prisma.race.findUnique({ where: { id: raceId } });
    if (!race) {
      throw new NotFoundException('Race not found.');
    }
    if (race.creatorId !== userId) {
      throw new ForbiddenException('Only the race creator can cancel it.');
    }
    if (race.status !== RaceStatus.waiting) {
      throw new BadRequestException(
        'A race can only be cancelled before it becomes active.',
      );
    }

    const updated = await this.prisma.race.update({
      where: { id: race.id },
      data: { status: RaceStatus.cancelled },
      include: { creator: true, opponent: true },
    });

    return this.formatRace(updated);
  }

  async recordProgress(
    userId: string,
    raceId: string,
    dto: ProgressUpdateDto,
    isFinal = false,
  ) {
    const race = await this.prisma.race.findUnique({
      where: { id: raceId },
      include: { creator: true, opponent: true },
    });
    if (!race) {
      throw new NotFoundException('Race not found.');
    }
    if (race.status !== RaceStatus.active) {
      throw new BadRequestException(
        `Cannot submit progress while race status is '${race.status}'.`,
      );
    }

    const isCreator = race.creatorId === userId;
    const isOpponent = race.opponentId === userId;
    if (!isCreator && !isOpponent) {
      throw new ForbiddenException('You are not a participant in this race.');
    }

    const nowUtc = new Date();
    const recordedAtMs = normalizeTimestampMs(dto.timestamp);
    const recordedAt = new Date(recordedAtMs);

    // Reject timestamps wildly outside the active UTC race window (allow 2 min grace)
    if (
      race.startTime &&
      recordedAt.getTime() < race.startTime.getTime() - 120_000
    ) {
      throw new BadRequestException(
        'Progress timestamp cannot precede the race start time.',
      );
    }
    if (
      race.endTime &&
      recordedAt.getTime() > race.endTime.getTime() + 120_000
    ) {
      throw new BadRequestException(
        'Progress timestamp exceeds the allowed race end window.',
      );
    }

    const prevPoint = await this.prisma.raceProgressPoint.findFirst({
      where: { raceId: race.id, userId },
      orderBy: { recordedAt: 'desc' },
    });

    const check = this.antiCheatService.validateProgressPoint(
      prevPoint
        ? {
            recordedAt: prevPoint.recordedAt,
            latitude: prevPoint.latitude,
            longitude: prevPoint.longitude,
            accuracy: prevPoint.accuracy,
            distanceMeters: prevPoint.distanceMeters,
            steps: prevPoint.steps,
            calories: prevPoint.calories,
            speedKmh: prevPoint.speedKmh,
            accelerationMagnitude: prevPoint.accelerationMagnitude,
            accelerometerFreqHz: prevPoint.accelerometerFreqHz,
            mockLocation: prevPoint.mockLocation,
            provider: prevPoint.provider,
          }
        : null,
      {
        recordedAt,
        latitude: dto.latitude,
        longitude: dto.longitude,
        accuracy: dto.accuracy,
        distanceMeters: dto.distance_meters,
        steps: dto.steps,
        calories: dto.calories,
        speedKmh: dto.speed_kmh,
        accelerationMagnitude: dto.acceleration_magnitude,
        accelerometerFreqHz: dto.accelerometer_freq_hz ?? null,
        mockLocation: dto.mock_location,
        provider: dto.provider ?? 'gps',
      },
    );

    if (!check.valid) {
      throw new BadRequestException(check.reason ?? 'Invalid progress update.');
    }

    const expiresAt = new Date(
      nowUtc.getTime() + this.retentionDays * 24 * 60 * 60 * 1000,
    );

    await this.prisma.raceProgressPoint.create({
      data: {
        raceId: race.id,
        userId,
        recordedAt,
        latitude: dto.latitude,
        longitude: dto.longitude,
        accuracy: dto.accuracy,
        distanceMeters: dto.distance_meters,
        steps: dto.steps,
        calories: dto.calories,
        speedKmh: dto.speed_kmh,
        accelerationMagnitude: dto.acceleration_magnitude,
        accelerometerFreqHz: dto.accelerometer_freq_hz ?? null,
        mockLocation: dto.mock_location,
        provider: dto.provider ?? 'gps',
        clientSuspicionScore: dto.client_suspicion_score ?? null,
        isFinal,
        expiresAt,
      },
    });

    const updatedRace = await this.prisma.race.update({
      where: { id: race.id },
      data: isCreator
        ? {
            creatorDistanceMeters: Math.max(
              race.creatorDistanceMeters,
              dto.distance_meters,
            ),
            creatorSteps: Math.max(race.creatorSteps, dto.steps),
            creatorCalories: Math.max(race.creatorCalories, dto.calories),
            ...(dto.client_suspicion_score !== undefined
              ? { creatorClientSuspicionScore: dto.client_suspicion_score }
              : {}),
            ...(isFinal ? { creatorSubmitted: true } : {}),
          }
        : {
            opponentDistanceMeters: Math.max(
              race.opponentDistanceMeters,
              dto.distance_meters,
            ),
            opponentSteps: Math.max(race.opponentSteps, dto.steps),
            opponentCalories: Math.max(race.opponentCalories, dto.calories),
            ...(dto.client_suspicion_score !== undefined
              ? { opponentClientSuspicionScore: dto.client_suspicion_score }
              : {}),
            ...(isFinal ? { opponentSubmitted: true } : {}),
          },
      include: { creator: true, opponent: true },
    });

    await this.invalidateLiveRaceCache();
    await this.redis.publish('race:updates', {
      event: 'progress_update',
      race_id: updatedRace.id,
      user_id: userId,
      distance_meters: dto.distance_meters,
      steps: dto.steps,
      calories: dto.calories,
      is_final: isFinal,
    });

    // Check if race should finalize now (both submitted, solo finished, or UTC timer expired)
    const timeExpired =
      updatedRace.endTime !== null && nowUtc.getTime() >= updatedRace.endTime.getTime();
    const allSubmitted =
      updatedRace.opponentId === null
        ? updatedRace.creatorSubmitted
        : updatedRace.creatorSubmitted && updatedRace.opponentSubmitted;

    if (allSubmitted || timeExpired) {
      return this.finalizeRace(updatedRace.id);
    }

    return {
      race: this.formatRace(updatedRace),
      server_warnings: check.quickEvents,
    };
  }

  async submitFinalResult(
    userId: string,
    raceId: string,
    dto: SubmitFinalResultDto,
  ) {
    return this.recordProgress(userId, raceId, dto, true);
  }

  /**
   * Server-authoritative race finalization protected by Redis lock and idempotent
   * DB transaction so stats and leaderboards are never double-credited.
   */
  async finalizeRace(raceId: string) {
    const lockKey = `lock:finalize:race:${raceId}`;
    const acquired = await this.redis.acquireLock(lockKey, 20);
    if (!acquired) {
      const latest = await this.prisma.race.findUnique({
        where: { id: raceId },
        include: { creator: true, opponent: true },
      });
      if (!latest) throw new NotFoundException('Race not found.');
      return { race: this.formatRace(latest), finalized: latest.statsApplied };
    }

    try {
      const finalized = await this.prisma.$transaction(async (tx) => {
        const race = await tx.race.findUnique({
          where: { id: raceId },
          include: { creator: true, opponent: true },
        });

        if (!race) {
          throw new NotFoundException('Race not found.');
        }

        if (race.statsApplied || race.status === RaceStatus.cancelled) {
          return race;
        }

        const [creatorPoints, opponentPoints] = await Promise.all([
          tx.raceProgressPoint.findMany({
            where: { raceId: race.id, userId: race.creatorId },
            orderBy: { recordedAt: 'asc' },
          }),
          race.opponentId
            ? tx.raceProgressPoint.findMany({
                where: { raceId: race.id, userId: race.opponentId },
                orderBy: { recordedAt: 'asc' },
              })
            : Promise.resolve([]),
        ]);

        const creatorEval = this.antiCheatService.evaluateParticipant(
          creatorPoints,
          {
            raceType: race.type,
            durationMinutes: race.durationMinutes,
            startTime: race.startTime,
            fallbackDistanceMeters: race.creatorDistanceMeters,
            fallbackSteps: race.creatorSteps,
            fallbackCalories: race.creatorCalories,
          },
        );

        const opponentEval = race.opponentId
          ? this.antiCheatService.evaluateParticipant(opponentPoints, {
              raceType: race.type,
              durationMinutes: race.durationMinutes,
              startTime: race.startTime,
              fallbackDistanceMeters: race.opponentDistanceMeters,
              fallbackSteps: race.opponentSteps,
              fallbackCalories: race.opponentCalories,
            })
          : null;

        const isCompetitive =
          race.type === RaceType.sprint || race.type === RaceType.endurance;

        const winnerId = isCompetitive
          ? this.determineWinnerId(race, creatorEval, opponentEval)
          : null;

        const finalStatus = this.determineRaceStatus(
          race,
          creatorEval,
          opponentEval,
        );

        const updatedRace = await tx.race.update({
          where: { id: race.id },
          data: {
            status: finalStatus,
            endTime: race.endTime ?? new Date(),
            winnerId,
            creatorDistanceMeters: creatorEval.verifiedDistanceMeters,
            creatorSteps: creatorEval.verifiedSteps,
            creatorCalories: creatorEval.verifiedCalories,
            creatorSuspicionScore: creatorEval.suspicionScore,
            creatorAntiCheatDecision: creatorEval.decision,
            creatorSuspicionEvents:
              creatorEval.events as unknown as Prisma.InputJsonValue,
            ...(opponentEval
              ? {
                  opponentDistanceMeters: opponentEval.verifiedDistanceMeters,
                  opponentSteps: opponentEval.verifiedSteps,
                  opponentCalories: opponentEval.verifiedCalories,
                  opponentSuspicionScore: opponentEval.suspicionScore,
                  opponentAntiCheatDecision: opponentEval.decision,
                  opponentSuspicionEvents:
                    opponentEval.events as unknown as Prisma.InputJsonValue,
                }
              : {}),
            statsApplied: true,
          },
          include: { creator: true, opponent: true },
        });

        // Update user statistics ONLY if anti-cheat result is VALID or VALID_BUT_FLAGGED
        if (creatorEval.shouldCountTowardStats) {
          await this.applyUserStats(
            tx,
            race.creatorId,
            creatorEval.verifiedDistanceMeters,
            creatorEval.verifiedCalories,
            winnerId === race.creatorId,
          );
        }

        if (race.opponentId && opponentEval?.shouldCountTowardStats) {
          await this.applyUserStats(
            tx,
            race.opponentId,
            opponentEval.verifiedDistanceMeters,
            opponentEval.verifiedCalories,
            winnerId === race.opponentId,
          );
        }

        return updatedRace;
      });

      await Promise.all([
        this.invalidateLiveRaceCache(),
        this.redis.deleteByPrefix('leaderboards:'),
        this.redis.publish('race:updates', {
          event: 'race_finalized',
          race_id: finalized.id,
          status: finalized.status,
          winner_id: finalized.winnerId,
        }),
      ]);

      return { race: this.formatRace(finalized), finalized: true };
    } finally {
      await this.redis.releaseLock(lockKey);
    }
  }

  async getRaceById(userId: string, raceId: string) {
    const race = await this.prisma.race.findUnique({
      where: { id: raceId },
      include: { creator: true, opponent: true },
    });
    if (!race) {
      throw new NotFoundException('Race not found.');
    }

    const isParticipant =
      race.creatorId === userId || race.opponentId === userId;
    if (!race.isPublic && !isParticipant) {
      throw new ForbiddenException('You do not have access to this private race.');
    }

    return this.formatRace(race);
  }

  async getMyRaceHistory(
    userId: string,
    query: PaginationQueryDto,
  ): Promise<PaginatedResponse<ReturnType<RacesService['formatRace']>>> {
    const skip = (query.page - 1) * query.limit;
    const where: Prisma.RaceWhereInput = {
      OR: [{ creatorId: userId }, { opponentId: userId }],
    };

    const [rows, total] = await Promise.all([
      this.prisma.race.findMany({
        where,
        include: { creator: true, opponent: true },
        orderBy: { createdAt: 'desc' },
        skip,
        take: query.limit,
      }),
      this.prisma.race.count({ where }),
    ]);

    const totalPages = Math.max(1, Math.ceil(total / query.limit));
    return {
      items: rows.map((r) => this.formatRace(r)),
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

  async getLiveRaces(userId?: string) {
    const friendIds = userId ? await this.friendsService.getFriendIds(userId) : [];
    const cacheKey = userId ? `live-races:${userId}` : 'live-races:public';
    const cached = await this.redis.getJson<unknown[]>(cacheKey);
    if (cached) return cached;

    const nowMs = Date.now();
    const visibilityFilter: Prisma.RaceWhereInput = userId
      ? {
          OR: [
            { isPublic: true },
            { creatorId: userId },
            { opponentId: userId },
            ...(friendIds.length > 0
              ? [
                  { creatorId: { in: friendIds } },
                  { opponentId: { in: friendIds } },
                ]
              : []),
          ],
        }
      : { isPublic: true };

    const races = await this.prisma.race.findMany({
      where: {
        status: RaceStatus.active,
        ...visibilityFilter,
      },
      include: { creator: true, opponent: true },
      orderBy: { startTime: 'desc' },
      take: 50,
    });

    const formatted = races.map((r) => {
      const elapsedSeconds = r.startTime
        ? Math.max(0, Math.floor((nowMs - r.startTime.getTime()) / 1000))
        : 0;
      const remainingSeconds = r.endTime
        ? Math.max(0, Math.floor((r.endTime.getTime() - nowMs) / 1000))
        : null;

      return {
        id: r.id,
        type: r.type,
        duration_minutes: r.durationMinutes,
        elapsed_seconds: elapsedSeconds,
        remaining_seconds: remainingSeconds,
        start_time: r.startTime?.toISOString() ?? null,
        end_time: r.endTime?.toISOString() ?? null,
        participants: [
          {
            user_id: r.creatorId,
            display_name: r.creator.displayName,
            distance_meters: Number(r.creatorDistanceMeters.toFixed(1)),
            steps: r.creatorSteps,
            calories: Number(r.creatorCalories.toFixed(1)),
          },
          ...(r.opponent
            ? [
                {
                  user_id: r.opponent.id,
                  display_name: r.opponent.displayName,
                  distance_meters: Number(r.opponentDistanceMeters.toFixed(1)),
                  steps: r.opponentSteps,
                  calories: Number(r.opponentCalories.toFixed(1)),
                },
              ]
            : []),
        ],
      };
    });

    await this.redis.setJson(cacheKey, formatted, 10);
    return formatted;
  }

  /**
   * Finds and finalizes active races whose UTC end_time has passed.
   * Called periodically by [RaceFinalizerScheduler].
   */
  async finalizeExpiredRaces(): Promise<number> {
    const expired = await this.prisma.race.findMany({
      where: {
        status: RaceStatus.active,
        endTime: { lte: new Date() },
      },
      select: { id: true },
      take: 50,
    });

    let count = 0;
    for (const race of expired) {
      try {
        await this.finalizeRace(race.id);
        count++;
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        this.logger.error(`Failed to finalize expired race ${race.id}: ${msg}`);
      }
    }
    return count;
  }

  /**
   * Removes raw GPS telemetry points past their 14-day retention period.
   */
  async purgeExpiredRawPoints(): Promise<number> {
    const res = await this.prisma.raceProgressPoint.deleteMany({
      where: { expiresAt: { lte: new Date() } },
    });
    return res.count;
  }

  private resolveDurationMinutes(
    type: RaceType,
    requested?: number,
  ): number {
    if (type === RaceType.sprint) {
      if (
        requested === undefined ||
        !(ALLOWED_SPRINT_DURATIONS as readonly number[]).includes(requested)
      ) {
        throw new BadRequestException(
          `Sprint duration_minutes must be one of: ${ALLOWED_SPRINT_DURATIONS.join(', ')}.`,
        );
      }
      return requested;
    }
    if (type === RaceType.endurance) {
      return ENDURANCE_DURATION_MINUTES;
    }
    return requested && requested > 0 ? requested : 0;
  }

  private async assertNoActiveRace(
    userId: string,
    tx: Prisma.TransactionClient | PrismaService = this.prisma,
  ): Promise<void> {
    const existing = await tx.race.findFirst({
      where: {
        status: RaceStatus.active,
        OR: [{ creatorId: userId }, { opponentId: userId }],
      },
      select: { id: true, type: true },
    });
    if (existing) {
      throw new ConflictException(
        `User already has an active race (${existing.id}). Finish it before starting another.`,
      );
    }
  }

  private determineWinnerId(
    race: Race,
    creatorEval: AntiCheatEvaluationResult,
    opponentEval: AntiCheatEvaluationResult | null,
  ): string | null {
    const creatorEligible = creatorEval.shouldCountTowardStats;
    const opponentEligible =
      opponentEval !== null && opponentEval.shouldCountTowardStats;

    if (!race.opponentId) {
      return creatorEligible ? race.creatorId : null;
    }

    if (creatorEligible && !opponentEligible) return race.creatorId;
    if (!creatorEligible && opponentEligible) return race.opponentId;
    if (!creatorEligible && !opponentEligible) return null;

    if (creatorEval.verifiedDistanceMeters > opponentEval!.verifiedDistanceMeters) {
      return race.creatorId;
    }
    if (opponentEval!.verifiedDistanceMeters > creatorEval.verifiedDistanceMeters) {
      return race.opponentId;
    }
    return null; // Exact tie
  }

  private determineRaceStatus(
    race: Race,
    creatorEval: AntiCheatEvaluationResult,
    opponentEval: AntiCheatEvaluationResult | null,
  ): RaceStatus {
    if (!race.opponentId) {
      return creatorEval.decision === AntiCheatDecision.INVALIDATED
        ? RaceStatus.invalidated
        : RaceStatus.finished;
    }

    const bothInvalidated =
      creatorEval.decision === AntiCheatDecision.INVALIDATED &&
      opponentEval?.decision === AntiCheatDecision.INVALIDATED;

    return bothInvalidated ? RaceStatus.invalidated : RaceStatus.finished;
  }

  private async applyUserStats(
    tx: Prisma.TransactionClient,
    userId: string,
    distanceMeters: number,
    calories: number,
    isWin: boolean,
  ): Promise<void> {
    const current = await tx.user.findUnique({
      where: { id: userId },
      select: {
        totalDistanceMeters: true,
        totalCalories: true,
        totalWins: true,
        racesCompleted: true,
      },
    });
    if (!current) return;

    const newTotalDistance = current.totalDistanceMeters + Math.max(0, distanceMeters);
    const newLevel = calculateLevel(newTotalDistance);

    await tx.user.update({
      where: { id: userId },
      data: {
        totalDistanceMeters: newTotalDistance,
        totalCalories: current.totalCalories + Math.max(0, calories),
        totalWins: current.totalWins + (isWin ? 1 : 0),
        racesCompleted: current.racesCompleted + 1,
        level: newLevel,
      },
    });
  }

  async syncCompletedRace(userId: string, dto: SyncCompletedRaceDto) {
    const existing = await this.prisma.race.findUnique({
      where: { clientRaceKey: dto.client_race_key },
      include: { creator: true, opponent: true },
    });
    if (existing) {
      if (existing.creatorId !== userId) {
        throw new ForbiddenException('Race sync key belongs to another user.');
      }
      return this.formatRace(existing);
    }

    // Server-side sanity scoring for synced offline runs
    const avgSpeedKmh =
      dto.elapsed_seconds > 0
        ? (dto.distance_meters / dto.elapsed_seconds) * 3.6
        : 0;
    let score = dto.client_suspicion_score ?? 0;
    const events: Array<{ code: string; description: string; points: number }> = [];

    if (avgSpeedKmh > 35) {
      score += 40;
      events.push({ code: 'SPEED_OVER_35', description: `Avg speed ${avgSpeedKmh.toFixed(1)} km/h`, points: 40 });
    } else if (avgSpeedKmh > 28) {
      score += 20;
      events.push({ code: 'SPEED_OVER_28', description: `Avg speed ${avgSpeedKmh.toFixed(1)} km/h`, points: 20 });
    }

    if (dto.distance_meters >= 500 && dto.steps > 0) {
      const expectedDist = dto.steps * 0.74;
      const mismatch = Math.abs(dto.distance_meters - expectedDist) / dto.distance_meters;
      if (mismatch > 0.4) {
        score += 30;
        events.push({ code: 'STEP_DISTANCE_MISMATCH', description: 'Step count deviates >40% from distance', points: 30 });
      }
    }

    const decision: AntiCheatDecision =
      score >= 100
        ? AntiCheatDecision.INVALIDATED
        : score >= 70
          ? AntiCheatDecision.NEEDS_REVIEW
          : score >= 35
            ? AntiCheatDecision.VALID_BUT_FLAGGED
            : AntiCheatDecision.VALID;

    const countable =
      decision === AntiCheatDecision.VALID ||
      decision === AntiCheatDecision.VALID_BUT_FLAGGED;
    // Offline/client-synced runs have no verified server-side opponent duel, so never trust client did_win
    const didWinCountable = false;
    const completedAtMs = normalizeTimestampMs(dto.completed_at_ms);
    if (completedAtMs > Date.now() + 120_000) {
      throw new BadRequestException('Race completion timestamp cannot be in the future.');
    }
    const endTime = new Date(completedAtMs);
    const startTime = new Date(endTime.getTime() - dto.elapsed_seconds * 1000);

    let race: RaceWithUsers;
    try {
      race = await this.prisma.$transaction(async (tx) => {
        const created = await tx.race.create({
          data: {
            clientRaceKey: dto.client_race_key,
            creatorId: userId,
            type: dto.type,
            durationMinutes: dto.duration_minutes,
            status: countable ? RaceStatus.finished : RaceStatus.invalidated,
            isPublic: false,
            startTime,
            endTime,
            creatorReady: true,
            creatorSubmitted: true,
            creatorDistanceMeters: dto.distance_meters,
            creatorSteps: dto.steps,
            creatorCalories: dto.calories,
            creatorSuspicionScore: score,
            creatorClientSuspicionScore: dto.client_suspicion_score ?? null,
            creatorAntiCheatDecision: decision,
            creatorSuspicionEvents: events as Prisma.InputJsonValue,
            winnerId: didWinCountable ? userId : null,
            statsApplied: countable,
          },
          include: { creator: true, opponent: true },
        });

        if (countable) {
          const current = await tx.user.findUnique({ where: { id: userId } });
          if (current) {
            const newTotalDist = current.totalDistanceMeters + dto.distance_meters;
            await tx.user.update({
              where: { id: userId },
              data: {
                totalDistanceMeters: newTotalDist,
                totalCalories: current.totalCalories + dto.calories,
                totalWins: current.totalWins + (didWinCountable ? 1 : 0),
                racesCompleted: current.racesCompleted + 1,
                level: calculateLevel(newTotalDist),
              },
            });
          }
        }
        return created;
      });
    } catch (err) {
      if (
        err instanceof Prisma.PrismaClientKnownRequestError &&
        err.code === 'P2002'
      ) {
        const duplicate = await this.prisma.race.findUnique({
          where: { clientRaceKey: dto.client_race_key },
          include: { creator: true, opponent: true },
        });
        if (duplicate) {
          if (duplicate.creatorId !== userId) {
            throw new ForbiddenException('Race sync key belongs to another user.');
          }
          return this.formatRace(duplicate);
        }
      }
      throw err;
    }

    await this.redis.deleteByPrefix('leaderboards:');
    await this.invalidateLiveRaceCache();
    return this.formatRace(race);
  }

  private async generateUniqueInviteCode(): Promise<string> {
    for (let attempt = 0; attempt < 8; attempt++) {
      const code = generateShortCode('WT', 6);
      const exists = await this.prisma.race.findUnique({
        where: { inviteCode: code },
        select: { id: true },
      });
      if (!exists) return code;
    }
    return generateShortCode('WT', 8);
  }

  private async invalidateLiveRaceCache(): Promise<void> {
    await this.redis.deleteByPrefix('live-races:');
  }

  formatRace(race: RaceWithUsers) {
    return {
      id: race.id,
      creator_id: race.creatorId,
      opponent_id: race.opponentId,
      creator: this.usersService.formatPublicUser(race.creator),
      opponent: race.opponent
        ? this.usersService.formatPublicUser(race.opponent)
        : null,
      type: race.type,
      duration_minutes: race.durationMinutes,
      status: race.status,
      is_public: race.isPublic,
      start_time: race.startTime?.toISOString() ?? null,
      end_time: race.endTime?.toISOString() ?? null,
      creator_ready: race.creatorReady,
      opponent_ready: race.opponentReady,
      creator_distance_meters: Number(race.creatorDistanceMeters.toFixed(1)),
      opponent_distance_meters: Number(race.opponentDistanceMeters.toFixed(1)),
      creator_steps: race.creatorSteps,
      opponent_steps: race.opponentSteps,
      creator_calories: Number(race.creatorCalories.toFixed(1)),
      opponent_calories: Number(race.opponentCalories.toFixed(1)),
      winner_id: race.winnerId,
      creator_suspicion_score: race.creatorSuspicionScore,
      opponent_suspicion_score: race.opponentSuspicionScore,
      creator_client_suspicion_score: race.creatorClientSuspicionScore,
      opponent_client_suspicion_score: race.opponentClientSuspicionScore,
      creator_anti_cheat_decision: race.creatorAntiCheatDecision,
      opponent_anti_cheat_decision: race.opponentAntiCheatDecision,
      creator_suspicion_events: race.creatorSuspicionEvents,
      opponent_suspicion_events: race.opponentSuspicionEvents,
      invite_code: race.inviteCode,
      created_at: race.createdAt.toISOString(),
      updated_at: race.updatedAt.toISOString(),
    };
  }
}

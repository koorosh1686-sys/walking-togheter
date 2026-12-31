import {
  BadRequestException,
  Body,
  Controller,
  Get,
  NotFoundException,
  Optional,
  Param,
  ParseUUIDPipe,
  Post,
  Query,
  UseGuards,
} from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiProperty, ApiPropertyOptional, ApiTags } from '@nestjs/swagger';
import {
  AntiCheatRiskLevel,
  EvidenceReviewStatus,
  RaceRoomStatus,
} from '@prisma/client';
import { IsIn, IsOptional, IsString, MaxLength } from 'class-validator';
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import { AdminGuard } from '../common/guards/admin.guard';
import { calculateLevelProgress } from '../common/utils/level.util';
import { PrismaService } from '../prisma/prisma.service';
import { compareParticipantsByRank } from '../races/race-rooms.service';
import { RedisService } from '../redis/redis.service';

class ReviewEvidenceDto {
  @ApiProperty({ enum: ['CLEARED', 'CONFIRMED_DQ'] })
  @IsIn(['CLEARED', 'CONFIRMED_DQ'])
  status!: 'CLEARED' | 'CONFIRMED_DQ';

  @ApiPropertyOptional({ maxLength: 400 })
  @IsOptional()
  @IsString()
  @MaxLength(400)
  note?: string;
}

@ApiTags('Anti-Cheat Review')
@ApiBearerAuth()
@UseGuards(AdminGuard)
@Controller('admin/anti-cheat')
export class AntiCheatReviewController {
  constructor(
    private readonly prisma: PrismaService,
    @Optional() private readonly redis?: RedisService,
  ) {}

  @Get('evidence')
  @ApiOperation({ summary: 'List anti-cheat evidence records (ADMIN only)' })
  async listEvidence(@Query('status') status?: string) {
    const validStatus =
      status && Object.values(EvidenceReviewStatus).includes(status as EvidenceReviewStatus)
        ? (status as EvidenceReviewStatus)
        : undefined;

    const rows = await this.prisma.antiCheatEvidence.findMany({
      where: validStatus ? { reviewStatus: validStatus } : undefined,
      include: {
        user: { select: { id: true, displayName: true, username: true } },
        room: { select: { id: true, roomName: true, status: true } },
      },
      orderBy: { createdAt: 'desc' },
      take: 100,
    });

    return {
      success: true,
      data: rows.map((r) => ({
        id: r.id,
        room_id: r.roomId,
        race_id: r.raceId,
        user: r.user,
        room: r.room,
        risk_level: r.riskLevel,
        suspicion_score: r.suspicionScore,
        confidence: r.confidence,
        signals: r.signals,
        evidence_summary: r.evidenceSummary,
        review_status: r.reviewStatus,
        reviewed_at: r.reviewedAt?.toISOString() ?? null,
        review_note: r.reviewNote,
        created_at: r.createdAt.toISOString(),
      })),
    };
  }

  @Post('evidence/:id/review')
  @ApiOperation({ summary: 'Confirm DQ or clear flagged anti-cheat evidence (ADMIN only)' })
  async reviewEvidence(
    @CurrentUser() admin: AuthenticatedUser,
    @Param('id', ParseUUIDPipe) id: string,
    @Body() dto: ReviewEvidenceDto,
  ) {
    const evidence = await this.prisma.antiCheatEvidence.findUnique({
      where: { id },
    });
    if (!evidence) {
      throw new NotFoundException('Anti-cheat evidence record not found.');
    }

    const reviewStatus =
      dto.status === 'CONFIRMED_DQ'
        ? EvidenceReviewStatus.CONFIRMED_DQ
        : EvidenceReviewStatus.CLEARED;

    const updated = await this.prisma.$transaction(async (tx) => {
      const saved = await tx.antiCheatEvidence.update({
        where: { id },
        data: {
          reviewStatus,
          reviewedById: admin.id,
          reviewedAt: new Date(),
          reviewNote: dto.note?.trim() || null,
        },
      });

      if (evidence.roomId) {
        if (typeof (tx as any).$queryRaw === 'function') {
          await tx.$queryRaw`SELECT "id" FROM "race_rooms" WHERE "id" = ${evidence.roomId}::uuid FOR UPDATE`;
        }
        const room = await tx.raceRoom.findUnique({
          where: { id: evidence.roomId },
          select: { id: true, status: true, statsApplied: true, winnerId: true },
        });
        const prevResults = await tx.raceResult.findMany({
          where: { roomId: evidence.roomId },
        });
        const prevResultByUser = new Map(prevResults.map((r) => [r.userId, r]));
        const prevWinnerId = room?.winnerId ?? null;

        const isDq = reviewStatus === EvidenceReviewStatus.CONFIRMED_DQ;
        await tx.raceRoomParticipant.updateMany({
          where: { roomId: evidence.roomId, userId: evidence.userId },
          data: {
            disqualified: isDq,
            antiCheatRiskLevel: isDq
              ? AntiCheatRiskLevel.DISQUALIFIED
              : AntiCheatRiskLevel.NORMAL,
            disqualificationReason: isDq
              ? dto.note?.trim() || 'Confirmed fair-play violation.'
              : null,
          },
        });

        await tx.raceResult.updateMany({
          where: { roomId: evidence.roomId, userId: evidence.userId },
          data: {
            disqualified: isDq,
            countedTowardStats: !isDq,
            antiCheatRiskLevel: isDq
              ? AntiCheatRiskLevel.DISQUALIFIED
              : AntiCheatRiskLevel.NORMAL,
            disqualificationReason: isDq
              ? dto.note?.trim() || 'Confirmed fair-play violation.'
              : null,
          },
        });

        // Recompute standings deterministically using the shared authoritative comparator
        const results = await tx.raceResult.findMany({
          where: { roomId: evidence.roomId },
        });
        if (results.length > 0) {
          const eligible = results
            .filter(
              (r) =>
                !r.disqualified &&
                r.antiCheatRiskLevel !== AntiCheatRiskLevel.UNDER_REVIEW,
            )
            .sort((a, b) =>
              compareParticipantsByRank(
                {
                  userId: a.userId,
                  validatedDistanceMeters: a.distanceMeters,
                  steps: a.steps,
                  disqualified: a.disqualified,
                  antiCheatRiskLevel: a.antiCheatRiskLevel,
                },
                {
                  userId: b.userId,
                  validatedDistanceMeters: b.distanceMeters,
                  steps: b.steps,
                  disqualified: b.disqualified,
                  antiCheatRiskLevel: b.antiCheatRiskLevel,
                },
              ),
            );
          const nextWinnerId = eligible[0]?.userId ?? null;
          for (let i = 0; i < eligible.length; i++) {
            await tx.raceResult.update({
              where: { id: eligible[i].id },
              data: { finalPosition: i + 1 },
            });
            await tx.raceRoomParticipant.updateMany({
              where: { roomId: evidence.roomId, userId: eligible[i].userId },
              data: { finalPosition: i + 1 },
            });
          }
          for (const ineligible of results.filter(
            (r) =>
              r.disqualified ||
              r.antiCheatRiskLevel === AntiCheatRiskLevel.UNDER_REVIEW,
          )) {
            await tx.raceResult.update({
              where: { id: ineligible.id },
              data: { finalPosition: null },
            });
            await tx.raceRoomParticipant.updateMany({
              where: { roomId: evidence.roomId, userId: ineligible.userId },
              data: { finalPosition: null },
            });
          }
          await tx.raceRoom.update({
            where: { id: evidence.roomId },
            data: { winnerId: nextWinnerId },
          });

          // Reconcile lifetime User stats when a COMPLETED room's eligibility or winner changes
          if (room?.status === RaceRoomStatus.COMPLETED && room.statsApplied) {
            for (const updatedRow of results) {
              const prevRow = prevResultByUser.get(updatedRow.userId);
              if (!prevRow) continue;
              const wasCounted = prevRow.countedTowardStats;
              const isNowCounted = updatedRow.countedTowardStats;
              const wasWin = wasCounted && prevWinnerId === updatedRow.userId;
              const isNowWin = isNowCounted && nextWinnerId === updatedRow.userId;

              const distDelta =
                (isNowCounted ? updatedRow.distanceMeters : 0) -
                (wasCounted ? prevRow.distanceMeters : 0);
              const calDelta =
                (isNowCounted ? updatedRow.calories : 0) -
                (wasCounted ? prevRow.calories : 0);
              const raceDelta = (isNowCounted ? 1 : 0) - (wasCounted ? 1 : 0);
              const winDelta = (isNowWin ? 1 : 0) - (wasWin ? 1 : 0);

              if (distDelta !== 0 || calDelta !== 0 || raceDelta !== 0 || winDelta !== 0) {
                const user = await tx.user.findUnique({
                  where: { id: updatedRow.userId },
                });
                if (user) {
                  const newDistance = Math.max(0, user.totalDistanceMeters + distDelta);
                  await tx.user.update({
                    where: { id: updatedRow.userId },
                    data: {
                      totalDistanceMeters: newDistance,
                      totalCalories: Math.max(0, user.totalCalories + calDelta),
                      racesCompleted: Math.max(0, user.racesCompleted + raceDelta),
                      totalWins: Math.max(0, user.totalWins + winDelta),
                      level: calculateLevelProgress(newDistance).level,
                    },
                  });
                }
              }
            }
          }
        }
      }

      return saved;
    });

    if (!updated) {
      throw new BadRequestException('Failed to update evidence record.');
    }

    if (evidence.roomId) {
      await this.redis?.deleteByPrefix('leaderboards:');
    }

    return {
      success: true,
      data: {
        id: updated.id,
        review_status: updated.reviewStatus,
        reviewed_at: updated.reviewedAt?.toISOString() ?? null,
        review_note: updated.reviewNote,
      },
    };
  }
}

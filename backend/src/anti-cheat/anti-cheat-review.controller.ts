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
} from '@prisma/client';
import { IsIn, IsOptional, IsString, MaxLength } from 'class-validator';
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import { AdminGuard } from '../common/guards/admin.guard';
import { PrismaService } from '../prisma/prisma.service';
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

        // Recompute standings deterministically inside the room
        const results = await tx.raceResult.findMany({
          where: { roomId: evidence.roomId },
        });
        if (results.length > 0) {
          const eligible = results
            .filter((r) => !r.disqualified)
            .sort((a, b) => b.distanceMeters - a.distanceMeters);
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
          for (const dq of results.filter((r) => r.disqualified)) {
            await tx.raceResult.update({
              where: { id: dq.id },
              data: { finalPosition: null },
            });
            await tx.raceRoomParticipant.updateMany({
              where: { roomId: evidence.roomId, userId: dq.userId },
              data: { finalPosition: null },
            });
          }
          await tx.raceRoom.update({
            where: { id: evidence.roomId },
            data: { winnerId: eligible[0]?.userId ?? null },
          });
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

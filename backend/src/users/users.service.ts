import { Injectable, NotFoundException } from '@nestjs/common';
import { User } from '@prisma/client';
import { calculateLevelProgress } from '../common/utils/level.util';
import { FirebaseAdminService } from '../firebase/firebase-admin.service';
import { PrismaService } from '../prisma/prisma.service';
import { UpdateProfileDto } from './dto/users.dto';

@Injectable()
export class UsersService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly firebaseAdmin: FirebaseAdminService,
  ) {}

  async getMe(userId: string) {
    const user = await this.prisma.user.findUnique({ where: { id: userId } });
    if (!user) {
      throw new NotFoundException('User not found.');
    }
    return this.formatPublicUser(user, true);
  }

  async updateMe(userId: string, dto: UpdateProfileDto) {
    const updated = await this.prisma.user.update({
      where: { id: userId },
      data: {
        ...(dto.display_name !== undefined
          ? { displayName: dto.display_name.trim() }
          : {}),
        ...(dto.avatar_url !== undefined ? { avatarUrl: dto.avatar_url } : {}),
        ...(dto.bio !== undefined ? { bio: dto.bio.trim() || null } : {}),
        ...(dto.weight_kg !== undefined ? { weightKg: dto.weight_kg } : {}),
        ...(dto.daily_goal_km !== undefined
          ? { dailyGoalKm: dto.daily_goal_km }
          : {}),
      },
    });
    return this.formatPublicUser(updated, true);
  }

  async deleteMe(userId: string) {
    const user = await this.prisma.user.findUnique({
      where: { id: userId },
      select: { id: true, firebaseUid: true },
    });
    if (!user) {
      throw new NotFoundException('User not found.');
    }

    await this.prisma.user.delete({ where: { id: userId } });
    if (user.firebaseUid) {
      await this.firebaseAdmin.deleteFirebaseUser(user.firebaseUid);
    }
    return { deleted: true };
  }

  async getUserStats(userId: string) {
    const user = await this.prisma.user.findUnique({ where: { id: userId } });
    if (!user) {
      throw new NotFoundException('User not found.');
    }
    const levelProgress = calculateLevelProgress(user.totalDistanceMeters);
    return {
      user_id: user.id,
      total_distance_meters: Number(user.totalDistanceMeters.toFixed(1)),
      total_wins: user.totalWins,
      total_calories: Number(user.totalCalories.toFixed(1)),
      races_completed: user.racesCompleted,
      ...levelProgress,
    };
  }

  formatPublicUser(user: User, includePrivateFields = false) {
    const levelProgress = calculateLevelProgress(user.totalDistanceMeters);
    return {
      id: user.id,
      ...(includePrivateFields
        ? {
            firebase_uid: user.firebaseUid,
            email: user.email,
            email_verified: user.emailVerified,
            friend_code: user.friendCode,
            is_guest: user.isGuest,
            weight_kg: user.weightKg,
            daily_goal_km: user.dailyGoalKm,
          }
        : {}),
      display_name: user.displayName,
      avatar_url: user.avatarUrl,
      bio: user.bio,
      total_distance_meters: Number(user.totalDistanceMeters.toFixed(1)),
      total_wins: user.totalWins,
      level: levelProgress.level,
      level_progress: levelProgress,
      total_calories: Number(user.totalCalories.toFixed(1)),
      races_completed: user.racesCompleted,
      created_at: user.createdAt.toISOString(),
      updated_at: user.updatedAt.toISOString(),
    };
  }
}

import {
  ConflictException,
  Injectable,
  NotFoundException,
  Optional,
} from '@nestjs/common';
import { FriendshipStatus, Prisma, User } from '@prisma/client';
import { calculateLevelProgress } from '../common/utils/level.util';
import { normalizeLocale } from '../i18n/locales';
import { PrismaService } from '../prisma/prisma.service';
import { RealtimeGateway } from '../realtime/realtime.gateway';
import { UpdateProfileDto } from './dto/users.dto';

export type RelationshipStatus =
  | 'SELF'
  | 'NONE'
  | 'FRIEND'
  | 'OUTGOING_PENDING'
  | 'INCOMING_PENDING'
  | 'BLOCKED_BY_ME'
  | 'BLOCKED_ME';

@Injectable()
export class UsersService {
  constructor(
    private readonly prisma: PrismaService,
    @Optional() private readonly realtime?: RealtimeGateway,
  ) {}

  async getMe(userId: string) {
    const user = await this.prisma.user.findUnique({ where: { id: userId } });
    if (!user) {
      throw new NotFoundException('User not found.');
    }
    return this.formatPublicUser(user, true);
  }

  async updateMe(userId: string, dto: UpdateProfileDto) {
    let normalizedUsername: string | undefined;
    if (dto.username !== undefined) {
      normalizedUsername = dto.username.trim().toLowerCase();
      const taken = await this.prisma.user.findFirst({
        where: { username: normalizedUsername, id: { not: userId } },
        select: { id: true },
      });
      if (taken) {
        throw new ConflictException('That username is already taken.');
      }
    }

    try {
      const updated = await this.prisma.user.update({
        where: { id: userId },
        data: {
          ...(dto.display_name !== undefined
            ? { displayName: dto.display_name.trim() }
            : {}),
          ...(normalizedUsername !== undefined
            ? { username: normalizedUsername }
            : {}),
          ...(dto.bio !== undefined ? { bio: dto.bio.trim() || null } : {}),
          ...(dto.weight_kg !== undefined ? { weightKg: dto.weight_kg } : {}),
          ...(dto.daily_goal_km !== undefined
            ? { dailyGoalKm: dto.daily_goal_km }
            : {}),
          ...(dto.preferred_locale !== undefined
            ? { preferredLocale: normalizeLocale(dto.preferred_locale) }
            : {}),
          ...(dto.show_online_status !== undefined
            ? { showOnlineStatus: dto.show_online_status }
            : {}),
          ...(dto.show_last_seen !== undefined
            ? { showLastSeen: dto.show_last_seen }
            : {}),
        },
      });
      return this.formatPublicUser(updated, true);
    } catch (err) {
      if (
        err instanceof Prisma.PrismaClientKnownRequestError &&
        err.code === 'P2002'
      ) {
        throw new ConflictException('That username is already taken.');
      }
      throw err;
    }
  }

  async getLocale(userId: string) {
    const user = await this.prisma.user.findUnique({
      where: { id: userId },
      select: { preferredLocale: true },
    });
    if (!user) {
      throw new NotFoundException('User not found.');
    }
    return { preferred_locale: normalizeLocale(user.preferredLocale) };
  }

  async updateLocale(userId: string, rawLocale: string) {
    const normalized = normalizeLocale(rawLocale);
    const updated = await this.prisma.user.update({
      where: { id: userId },
      data: { preferredLocale: normalized },
      select: { preferredLocale: true, updatedAt: true },
    });
    return {
      preferred_locale: normalizeLocale(updated.preferredLocale),
      updated_at: updated.updatedAt.toISOString(),
    };
  }

  async deleteMe(userId: string) {
    const user = await this.prisma.user.findUnique({
      where: { id: userId },
      select: { id: true },
    });
    if (!user) {
      throw new NotFoundException('User not found.');
    }

    await this.prisma.user.delete({ where: { id: userId } });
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

  async searchUsers(viewerId: string, rawQuery: string) {
    const query = rawQuery.trim();
    if (query.length < 1) {
      return [];
    }

    const blocks = await this.prisma.userBlock.findMany({
      where: {
        OR: [{ blockerId: viewerId }, { blockedId: viewerId }],
      },
      select: { blockerId: true, blockedId: true },
    });
    const blockedIds = new Set<string>();
    for (const b of blocks) {
      blockedIds.add(b.blockerId === viewerId ? b.blockedId : b.blockerId);
    }

    const cleanUsername = query.replace(/^@/, '').toLowerCase();
    const upperCode = query.toUpperCase();

    const users = await this.prisma.user.findMany({
      where: {
        id: {
          notIn: [viewerId, ...Array.from(blockedIds)],
        },
        isGuest: false,
        OR: [
          { username: { equals: cleanUsername, mode: 'insensitive' } },
          { username: { contains: cleanUsername, mode: 'insensitive' } },
          { friendCode: { equals: upperCode, mode: 'insensitive' } },
          { friendCode: { contains: upperCode, mode: 'insensitive' } },
          { displayName: { contains: query, mode: 'insensitive' } },
        ],
      },
      take: 25,
      orderBy: [{ totalDistanceMeters: 'desc' }, { displayName: 'asc' }],
    });

    if (users.length === 0) return [];

    const userIds = users.map((u) => u.id);
    const friendships = await this.prisma.friendship.findMany({
      where: {
        OR: [
          { requesterId: viewerId, addresseeId: { in: userIds } },
          { requesterId: { in: userIds }, addresseeId: viewerId },
        ],
      },
    });

    const relMap = new Map<string, { status: RelationshipStatus; requestId: string | null }>();
    for (const f of friendships) {
      const otherId = f.requesterId === viewerId ? f.addresseeId : f.requesterId;
      if (f.status === FriendshipStatus.ACCEPTED) {
        relMap.set(otherId, { status: 'FRIEND', requestId: f.id });
      } else if (f.status === FriendshipStatus.PENDING) {
        relMap.set(otherId, {
          status: f.requesterId === viewerId ? 'OUTGOING_PENDING' : 'INCOMING_PENDING',
          requestId: f.id,
        });
      }
    }

    return users.map((u) => {
      const rel = relMap.get(u.id) ?? { status: 'NONE' as RelationshipStatus, requestId: null };
      const online = u.showOnlineStatus
        ? (this.realtime?.isUserOnline(u.id) ?? false)
        : false;
      return {
        ...this.formatPublicUser(u, false),
        friend_code: u.friendCode,
        online,
        last_seen_at: u.showLastSeen ? (u.lastSeenAt?.toISOString() ?? null) : null,
        relationship_status: rel.status,
        pending_request_id: rel.requestId,
      };
    });
  }

  async getPublicProfile(viewerId: string, targetUserId: string) {
    const user = await this.prisma.user.findUnique({ where: { id: targetUserId } });
    if (!user) {
      throw new NotFoundException('User profile not found.');
    }

    if (viewerId === targetUserId) {
      return {
        ...this.formatPublicUser(user, true),
        online: this.realtime?.isUserOnline(user.id) ?? false,
        last_seen_at: user.lastSeenAt?.toISOString() ?? null,
        relationship_status: 'SELF' as RelationshipStatus,
        pending_request_id: null,
        is_blocked: false,
      };
    }

    const [block, friendship] = await Promise.all([
      this.prisma.userBlock.findFirst({
        where: {
          OR: [
            { blockerId: viewerId, blockedId: targetUserId },
            { blockerId: targetUserId, blockedId: viewerId },
          ],
        },
      }),
      this.prisma.friendship.findFirst({
        where: {
          OR: [
            { requesterId: viewerId, addresseeId: targetUserId },
            { requesterId: targetUserId, addresseeId: viewerId },
          ],
        },
      }),
    ]);

    let relationshipStatus: RelationshipStatus = 'NONE';
    let pendingRequestId: string | null = null;
    let isBlocked = false;

    if (block) {
      isBlocked = true;
      relationshipStatus =
        block.blockerId === viewerId ? 'BLOCKED_BY_ME' : 'BLOCKED_ME';
    } else if (friendship) {
      if (friendship.status === FriendshipStatus.ACCEPTED) {
        relationshipStatus = 'FRIEND';
      } else if (friendship.status === FriendshipStatus.PENDING) {
        pendingRequestId = friendship.id;
        relationshipStatus =
          friendship.requesterId === viewerId ? 'OUTGOING_PENDING' : 'INCOMING_PENDING';
      }
    }

    const hidePresence = block !== null;
    const online =
      !hidePresence && user.showOnlineStatus
        ? (this.realtime?.isUserOnline(user.id) ?? false)
        : false;
    const lastSeenAt =
      !hidePresence && user.showLastSeen
        ? (user.lastSeenAt?.toISOString() ?? null)
        : null;

    return {
      ...this.formatPublicUser(user, false),
      friend_code: relationshipStatus === 'BLOCKED_ME' ? null : user.friendCode,
      online,
      last_seen_at: lastSeenAt,
      relationship_status: relationshipStatus,
      pending_request_id: pendingRequestId,
      is_blocked: isBlocked,
    };
  }

  formatPublicUser(user: User, includePrivateFields = false) {
    const levelProgress = calculateLevelProgress(user.totalDistanceMeters);
    return {
      id: user.id,
      ...(includePrivateFields
        ? {
            email: user.email,
            email_verified: user.emailVerified,
            friend_code: user.friendCode,
            is_guest: user.isGuest,
            weight_kg: user.weightKg,
            daily_goal_km: user.dailyGoalKm,
            preferred_locale: normalizeLocale(user.preferredLocale),
            show_online_status: user.showOnlineStatus,
            show_last_seen: user.showLastSeen,
            role: user.role,
          }
        : {}),
      username: user.username ?? null,
      display_name: user.displayName,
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

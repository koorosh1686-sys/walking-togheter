import {
  BadRequestException,
  ConflictException,
  ForbiddenException,
  Injectable,
  NotFoundException,
  Optional,
} from '@nestjs/common';
import { FriendshipStatus, NotificationType, Prisma } from '@prisma/client';
import { NotificationsService } from '../notifications/notifications.service';
import { PrismaService } from '../prisma/prisma.service';
import { RealtimeGateway } from '../realtime/realtime.gateway';
import { UsersService } from '../users/users.service';
import { SendFriendRequestDto } from './dto/friends.dto';

export type FriendListFilter = 'all' | 'online' | 'offline';

@Injectable()
export class FriendsService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly usersService: UsersService,
    private readonly notifications: NotificationsService,
    @Optional() private readonly realtime?: RealtimeGateway,
  ) {}

  async sendRequest(requesterId: string, dto: SendFriendRequestDto) {
    if (!dto.user_id && !dto.friend_code && !dto.username) {
      throw new BadRequestException(
        'Provide user_id, friend_code, or username to send a friend request.',
      );
    }

    const target = dto.user_id
      ? await this.prisma.user.findUnique({ where: { id: dto.user_id } })
      : dto.friend_code
        ? await this.prisma.user.findUnique({
            where: { friendCode: dto.friend_code.trim().toUpperCase() },
          })
        : await this.prisma.user.findUnique({
            where: { username: dto.username!.trim().replace(/^@/, '').toLowerCase() },
          });

    if (!target || target.isGuest) {
      throw new NotFoundException('Target user not found.');
    }

    if (target.id === requesterId) {
      throw new BadRequestException('You cannot send a friend request to yourself.');
    }

    const block = await this.prisma.userBlock.findFirst({
      where: {
        OR: [
          { blockerId: requesterId, blockedId: target.id },
          { blockerId: target.id, blockedId: requesterId },
        ],
      },
    });
    if (block) {
      throw new ForbiddenException('Cannot send a friend request to this user.');
    }

    const existing = await this.prisma.friendship.findFirst({
      where: {
        OR: [
          { requesterId, addresseeId: target.id },
          { requesterId: target.id, addresseeId: requesterId },
        ],
      },
    });

    if (existing) {
      if (existing.status === FriendshipStatus.ACCEPTED) {
        throw new ConflictException('You are already friends with this user.');
      }
      if (existing.status === FriendshipStatus.PENDING) {
        throw new ConflictException('A friend request is already pending.');
      }
      const reopened = await this.prisma.friendship.update({
        where: { id: existing.id },
        data: {
          requesterId,
          addresseeId: target.id,
          status: FriendshipStatus.PENDING,
        },
        include: { requester: true, addressee: true },
      });
      await this.notifications.notifyUsers({
        userIds: [target.id],
        type: NotificationType.FRIEND_INVITE,
        title: 'New friend request',
        body: `${reopened.requester.displayName} sent you a friend request.`,
        channelId: 'walking_together_races',
        data: {
          friendshipId: reopened.id,
          fromUserId: requesterId,
          screen: 'friends',
        },
      });
      this.realtime?.emitToUser(target.id, 'friend:request:updated', {
        type: 'incoming',
        request_id: reopened.id,
        from_user_id: requesterId,
        status: reopened.status,
      });
      return {
        id: reopened.id,
        status: reopened.status,
        addressee: this.usersService.formatPublicUser(reopened.addressee),
        created_at: reopened.createdAt.toISOString(),
      };
    }

    let created;
    try {
      created = await this.prisma.friendship.create({
        data: {
          requesterId,
          addresseeId: target.id,
          status: FriendshipStatus.PENDING,
        },
        include: { requester: true, addressee: true },
      });
    } catch (err) {
      if (
        err instanceof Prisma.PrismaClientKnownRequestError &&
        err.code === 'P2002'
      ) {
        throw new ConflictException('A friend request is already pending.');
      }
      throw err;
    }

    await this.notifications.notifyUsers({
      userIds: [target.id],
      type: NotificationType.FRIEND_INVITE,
      title: 'New friend request',
      body: `${created.requester.displayName} sent you a friend request.`,
      channelId: 'walking_together_races',
      data: {
        friendshipId: created.id,
        fromUserId: requesterId,
        screen: 'friends',
      },
    });

    this.realtime?.emitToUser(target.id, 'friend:request:updated', {
      type: 'incoming',
      request_id: created.id,
      from_user_id: requesterId,
      status: created.status,
    });

    return {
      id: created.id,
      status: created.status,
      addressee: this.usersService.formatPublicUser(created.addressee),
      created_at: created.createdAt.toISOString(),
    };
  }

  async respondToRequest(
    currentUserId: string,
    requestId: string,
    accept: boolean,
  ) {
    const request = await this.prisma.friendship.findUnique({
      where: { id: requestId },
      include: { requester: true, addressee: true },
    });

    if (!request) {
      throw new NotFoundException('Friend request not found.');
    }

    if (request.addresseeId !== currentUserId) {
      throw new ForbiddenException(
        'Only the recipient can accept or reject this friend request.',
      );
    }

    if (request.status !== FriendshipStatus.PENDING) {
      throw new BadRequestException('This friend request is no longer pending.');
    }

    const updated = await this.prisma.friendship.update({
      where: { id: requestId },
      data: {
        status: accept ? FriendshipStatus.ACCEPTED : FriendshipStatus.REJECTED,
      },
      include: { requester: true },
    });

    this.realtime?.emitToUser(request.requesterId, 'friend:request:updated', {
      type: accept ? 'accepted' : 'rejected',
      request_id: updated.id,
      by_user_id: currentUserId,
      status: updated.status,
    });

    return {
      id: updated.id,
      status: updated.status,
      user: this.usersService.formatPublicUser(updated.requester),
      updated_at: updated.updatedAt.toISOString(),
    };
  }

  async cancelOutgoingRequest(currentUserId: string, requestId: string) {
    const request = await this.prisma.friendship.findUnique({
      where: { id: requestId },
    });
    if (!request) {
      throw new NotFoundException('Friend request not found.');
    }
    if (request.requesterId !== currentUserId) {
      throw new ForbiddenException('Only the sender can cancel this friend request.');
    }
    if (request.status !== FriendshipStatus.PENDING) {
      throw new BadRequestException('This friend request is no longer pending.');
    }

    await this.prisma.friendship.delete({ where: { id: requestId } });
    this.realtime?.emitToUser(request.addresseeId, 'friend:request:updated', {
      type: 'cancelled',
      request_id: requestId,
      by_user_id: currentUserId,
    });

    return { cancelled: true, request_id: requestId };
  }

  async listFriends(userId: string, filter: FriendListFilter = 'all') {
    const [friendships, blocks] = await Promise.all([
      this.prisma.friendship.findMany({
        where: {
          status: FriendshipStatus.ACCEPTED,
          OR: [{ requesterId: userId }, { addresseeId: userId }],
        },
        include: { requester: true, addressee: true },
        orderBy: { updatedAt: 'desc' },
      }),
      this.prisma.userBlock.findMany({
        where: { OR: [{ blockerId: userId }, { blockedId: userId }] },
        select: { blockerId: true, blockedId: true },
      }),
    ]);

    const blockedIds = new Set(
      blocks.map((b) => (b.blockerId === userId ? b.blockedId : b.blockerId)),
    );

    const items = friendships
      .map((f) => {
        const friend = f.requesterId === userId ? f.addressee : f.requester;
        if (blockedIds.has(friend.id)) return null;
        const online = friend.showOnlineStatus
          ? (this.realtime?.isUserOnline(friend.id) ?? false)
          : false;
        const lastSeenAt = friend.showLastSeen
          ? (friend.lastSeenAt?.toISOString() ?? null)
          : null;
        return {
          friendship_id: f.id,
          since: f.updatedAt.toISOString(),
          online,
          last_seen_at: lastSeenAt,
          friend: {
            ...this.usersService.formatPublicUser(friend),
            friend_code: friend.friendCode,
            online,
            last_seen_at: lastSeenAt,
          },
        };
      })
      .filter((item): item is NonNullable<typeof item> => item !== null);

    if (filter === 'online') return items.filter((i) => i.online);
    if (filter === 'offline') return items.filter((i) => !i.online);
    return items;
  }

  async listPendingRequests(userId: string) {
    const [incoming, outgoing] = await Promise.all([
      this.prisma.friendship.findMany({
        where: { addresseeId: userId, status: FriendshipStatus.PENDING },
        include: { requester: true },
        orderBy: { createdAt: 'desc' },
      }),
      this.prisma.friendship.findMany({
        where: { requesterId: userId, status: FriendshipStatus.PENDING },
        include: { addressee: true },
        orderBy: { createdAt: 'desc' },
      }),
    ]);

    return {
      incoming: incoming.map((r) => ({
        id: r.id,
        from: {
          ...this.usersService.formatPublicUser(r.requester),
          friend_code: r.requester.friendCode,
        },
        created_at: r.createdAt.toISOString(),
      })),
      outgoing: outgoing.map((r) => ({
        id: r.id,
        to: {
          ...this.usersService.formatPublicUser(r.addressee),
          friend_code: r.addressee.friendCode,
        },
        created_at: r.createdAt.toISOString(),
      })),
    };
  }

  async removeFriend(userId: string, friendUserId: string) {
    const existing = await this.prisma.friendship.findFirst({
      where: {
        status: FriendshipStatus.ACCEPTED,
        OR: [
          { requesterId: userId, addresseeId: friendUserId },
          { requesterId: friendUserId, addresseeId: userId },
        ],
      },
    });

    if (!existing) {
      throw new NotFoundException('Friendship not found.');
    }

    await this.prisma.friendship.delete({ where: { id: existing.id } });
    return { removed: true, friend_user_id: friendUserId };
  }

  async blockUser(blockerId: string, targetUserId: string) {
    if (blockerId === targetUserId) {
      throw new BadRequestException('You cannot block yourself.');
    }

    const target = await this.prisma.user.findUnique({
      where: { id: targetUserId },
      select: { id: true },
    });
    if (!target) {
      throw new NotFoundException('User not found.');
    }

    await this.prisma.$transaction(async (tx) => {
      await tx.friendship.deleteMany({
        where: {
          OR: [
            { requesterId: blockerId, addresseeId: targetUserId },
            { requesterId: targetUserId, addresseeId: blockerId },
          ],
        },
      });
      await tx.userBlock.upsert({
        where: {
          blockerId_blockedId: { blockerId, blockedId: targetUserId },
        },
        create: { blockerId, blockedId: targetUserId },
        update: {},
      });
    });

    return { blocked: true, user_id: targetUserId };
  }

  async unblockUser(blockerId: string, targetUserId: string) {
    await this.prisma.userBlock.deleteMany({
      where: { blockerId, blockedId: targetUserId },
    });
    return { blocked: false, user_id: targetUserId };
  }

  async listBlockedUsers(blockerId: string) {
    const rows = await this.prisma.userBlock.findMany({
      where: { blockerId },
      include: { blocked: true },
      orderBy: { createdAt: 'desc' },
    });
    return rows.map((row) => ({
      id: row.id,
      blocked_at: row.createdAt.toISOString(),
      user: this.usersService.formatPublicUser(row.blocked),
    }));
  }

  async isBlockedBetween(userA: string, userB: string): Promise<boolean> {
    const row = await this.prisma.userBlock.findFirst({
      where: {
        OR: [
          { blockerId: userA, blockedId: userB },
          { blockerId: userB, blockedId: userA },
        ],
      },
      select: { id: true },
    });
    return row !== null;
  }

  async getFriendIds(userId: string): Promise<string[]> {
    const rows = await this.prisma.friendship.findMany({
      where: {
        status: FriendshipStatus.ACCEPTED,
        OR: [{ requesterId: userId }, { addresseeId: userId }],
      },
      select: { requesterId: true, addresseeId: true },
    });
    return rows.map((r) =>
      r.requesterId === userId ? r.addresseeId : r.requesterId,
    );
  }
}

import {
  BadRequestException,
  ConflictException,
  ForbiddenException,
  Injectable,
  NotFoundException,
} from '@nestjs/common';
import { FriendshipStatus, NotificationType } from '@prisma/client';
import { NotificationsService } from '../notifications/notifications.service';
import { PrismaService } from '../prisma/prisma.service';
import { UsersService } from '../users/users.service';
import { SendFriendRequestDto } from './dto/friends.dto';

@Injectable()
export class FriendsService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly usersService: UsersService,
    private readonly notifications: NotificationsService,
  ) {}

  async sendRequest(requesterId: string, dto: SendFriendRequestDto) {
    if (!dto.user_id && !dto.friend_code) {
      throw new BadRequestException(
        'Provide either user_id or friend_code to send a friend request.',
      );
    }

    const target = dto.user_id
      ? await this.prisma.user.findUnique({ where: { id: dto.user_id } })
      : await this.prisma.user.findUnique({
          where: { friendCode: dto.friend_code!.trim().toUpperCase() },
        });

    if (!target || target.isGuest) {
      throw new NotFoundException('Target user not found.');
    }

    if (target.id === requesterId) {
      throw new BadRequestException('You cannot send a friend request to yourself.');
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
      // Allow re-sending after rejection
      const reopened = await this.prisma.friendship.update({
        where: { id: existing.id },
        data: {
          requesterId,
          addresseeId: target.id,
          status: FriendshipStatus.PENDING,
        },
        include: { addressee: true },
      });
      return {
        id: reopened.id,
        status: reopened.status,
        addressee: this.usersService.formatPublicUser(reopened.addressee),
        created_at: reopened.createdAt.toISOString(),
      };
    }

    const created = await this.prisma.friendship.create({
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
      body: `${created.requester.displayName} sent you a friend request.`,
      channelId: 'walking_together_races',
      data: {
        friendshipId: created.id,
        fromUserId: requesterId,
        screen: 'chat',
      },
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

    return {
      id: updated.id,
      status: updated.status,
      user: this.usersService.formatPublicUser(updated.requester),
      updated_at: updated.updatedAt.toISOString(),
    };
  }

  async listFriends(userId: string) {
    const friendships = await this.prisma.friendship.findMany({
      where: {
        status: FriendshipStatus.ACCEPTED,
        OR: [{ requesterId: userId }, { addresseeId: userId }],
      },
      include: { requester: true, addressee: true },
      orderBy: { updatedAt: 'desc' },
    });

    return friendships.map((f) => {
      const friend = f.requesterId === userId ? f.addressee : f.requester;
      return {
        friendship_id: f.id,
        since: f.updatedAt.toISOString(),
        friend: this.usersService.formatPublicUser(friend),
      };
    });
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
        from: this.usersService.formatPublicUser(r.requester),
        created_at: r.createdAt.toISOString(),
      })),
      outgoing: outgoing.map((r) => ({
        id: r.id,
        to: this.usersService.formatPublicUser(r.addressee),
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

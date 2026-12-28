import {
  BadRequestException,
  ForbiddenException,
  Injectable,
  NotFoundException,
} from '@nestjs/common';
import {
  ConversationRole,
  ConversationType,
  MessageType,
  NotificationType,
  Prisma,
} from '@prisma/client';
import { NotificationsService } from '../notifications/notifications.service';
import { PrismaService } from '../prisma/prisma.service';
import { RealtimeGateway } from '../realtime/realtime.gateway';
import {
  AddGroupMembersDto,
  CreateDirectConversationDto,
  CreateGroupConversationDto,
  SendMessageDto,
  UpdateGroupDto,
  UpdateMemberRoleDto,
} from './dto/chat.dto';

@Injectable()
export class ChatService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly realtime: RealtimeGateway,
    private readonly notifications: NotificationsService,
  ) {}

  async searchUsers(currentUserId: string, query: string) {
    const trimmed = query.trim();
    const blocks = await this.prisma.userBlock.findMany({
      where: {
        OR: [{ blockerId: currentUserId }, { blockedId: currentUserId }],
      },
      select: { blockerId: true, blockedId: true },
    });
    const blockedIds = blocks.map((b) =>
      b.blockerId === currentUserId ? b.blockedId : b.blockerId,
    );

    const users = await this.prisma.user.findMany({
      where: {
        id: { notIn: [currentUserId, ...blockedIds] },
        isGuest: false,
        ...(trimmed.length > 0
          ? {
              OR: [
                { displayName: { contains: trimmed, mode: 'insensitive' } },
                { username: { contains: trimmed.replace(/^@/, ''), mode: 'insensitive' } },
                { friendCode: { contains: trimmed, mode: 'insensitive' } },
              ],
            }
          : {}),
      },
      select: {
        id: true,
        displayName: true,
        username: true,
        friendCode: true,
        level: true,
        totalDistanceMeters: true,
        lastSeenAt: true,
        showOnlineStatus: true,
        showLastSeen: true,
      },
      orderBy: { displayName: 'asc' },
      take: 25,
    });

    return users.map((u) => ({
      id: u.id,
      display_name: u.displayName,
      username: u.username ?? null,
      friend_code: u.friendCode,
      level: u.level,
      total_distance_km: Number((u.totalDistanceMeters / 1000).toFixed(2)),
      online: u.showOnlineStatus ? this.realtime.isUserOnline(u.id) : false,
      last_seen_at: u.showLastSeen ? (u.lastSeenAt?.toISOString() ?? null) : null,
    }));
  }

  async listConversations(userId: string) {
    const memberships = await this.prisma.conversationMember.findMany({
      where: { userId },
      include: {
        conversation: {
          include: {
            members: {
              include: {
                user: {
                  select: {
                    id: true,
                    displayName: true,
                    username: true,
                    level: true,
                    lastSeenAt: true,
                    showOnlineStatus: true,
                    showLastSeen: true,
                  },
                },
              },
            },
            messages: {
              where: { deletedAt: null },
              orderBy: { createdAt: 'desc' },
              take: 1,
              include: {
                sender: { select: { id: true, displayName: true } },
              },
            },
          },
        },
      },
      orderBy: {
        conversation: { updatedAt: 'desc' },
      },
    });

    const formatted = await Promise.all(
      memberships.map(async (m) => {
        const conv = m.conversation;
        const unreadCount = await this.prisma.message.count({
          where: {
            conversationId: conv.id,
            senderId: { not: userId },
            deletedAt: null,
            ...(m.lastReadAt ? { createdAt: { gt: m.lastReadAt } } : {}),
          },
        });
        return this.formatConversation(conv, userId, unreadCount);
      }),
    );

    return formatted.sort((a, b) => {
      const aTime = a.last_message?.created_at ?? a.updated_at;
      const bTime = b.last_message?.created_at ?? b.updated_at;
      return bTime.localeCompare(aTime);
    });
  }

  async createOrGetDirectConversation(
    currentUserId: string,
    dto: CreateDirectConversationDto,
  ) {
    if (dto.target_user_id === currentUserId) {
      throw new BadRequestException('Cannot start a direct chat with yourself.');
    }

    const target = await this.prisma.user.findUnique({
      where: { id: dto.target_user_id },
      select: { id: true, isGuest: true },
    });
    if (!target || target.isGuest) {
      throw new NotFoundException('Target user not found.');
    }

    const block = await this.prisma.userBlock.findFirst({
      where: {
        OR: [
          { blockerId: currentUserId, blockedId: dto.target_user_id },
          { blockerId: dto.target_user_id, blockedId: currentUserId },
        ],
      },
      select: { id: true },
    });
    if (block) {
      throw new ForbiddenException('You cannot start a conversation with this user.');
    }

    const sorted = [currentUserId, dto.target_user_id].sort();
    const directKey = `dm:${sorted[0]}:${sorted[1]}`;

    let conv = await this.prisma.conversation.findUnique({
      where: { directKey },
      include: this.conversationInclude(),
    });

    if (!conv) {
      try {
        conv = await this.prisma.conversation.create({
          data: {
            type: ConversationType.DIRECT,
            directKey,
            creatorId: currentUserId,
            members: {
              create: [
                { userId: currentUserId, role: ConversationRole.MEMBER },
                { userId: dto.target_user_id, role: ConversationRole.MEMBER },
              ],
            },
          },
          include: this.conversationInclude(),
        });
      } catch (err: any) {
        if (err?.code === 'P2002') {
          conv = await this.prisma.conversation.findUnique({
            where: { directKey },
            include: this.conversationInclude(),
          });
        } else {
          throw err;
        }
      }
    }

    if (!conv) {
      throw new NotFoundException('Conversation could not be created.');
    }

    return this.formatConversation(conv, currentUserId, 0);
  }

  async createGroup(currentUserId: string, dto: CreateGroupConversationDto) {
    const memberIds = Array.from(
      new Set(dto.member_ids.filter((id) => id !== currentUserId)),
    );
    const blocks = await this.prisma.userBlock.findMany({
      where: {
        OR: [{ blockerId: currentUserId }, { blockedId: currentUserId }],
      },
      select: { blockerId: true, blockedId: true },
    });
    const blockedIds = new Set(
      blocks.map((b) => (b.blockerId === currentUserId ? b.blockedId : b.blockerId)),
    );
    const allowedMemberIds = memberIds.filter((id) => !blockedIds.has(id));
    const validUsers = await this.prisma.user.findMany({
      where: { id: { in: allowedMemberIds }, isGuest: false },
      select: { id: true },
    });
    if (validUsers.length === 0) {
      throw new BadRequestException('Select at least one valid member.');
    }

    const conv = await this.prisma.conversation.create({
      data: {
        type: ConversationType.GROUP,
        title: dto.title.trim(),
        description: dto.description?.trim() || null,
        creatorId: currentUserId,
        lastMessageAt: new Date(),
        members: {
          create: [
            { userId: currentUserId, role: ConversationRole.OWNER },
            ...validUsers.map((u) => ({
              userId: u.id,
              role: ConversationRole.MEMBER,
            })),
          ],
        },
        messages: {
          create: {
            senderId: currentUserId,
            type: MessageType.SYSTEM,
            body: `Group "${dto.title.trim()}" created.`,
          },
        },
      },
      include: this.conversationInclude(),
    });

    const targetIds = validUsers.map((u) => u.id);
    await this.notifications.notifyUsers({
      userIds: targetIds,
      type: NotificationType.GROUP_MESSAGE,
      title: `Added to ${dto.title.trim()}`,
      body: 'You were added to a new Walking Together group.',
      channelId: 'walking_together_messages',
      data: { conversationId: conv.id, screen: 'chat' },
      localization: {
        key: 'group_added',
        params: { groupTitle: dto.title.trim() },
      },
    });

    return this.formatConversation(conv, currentUserId, 0);
  }

  async getConversation(userId: string, conversationId: string) {
    await this.requireMembership(userId, conversationId);
    const conv = await this.prisma.conversation.findUnique({
      where: { id: conversationId },
      include: this.conversationInclude(),
    });
    if (!conv) throw new NotFoundException('Conversation not found.');
    return this.formatConversation(conv, userId, 0);
  }

  async updateGroup(userId: string, conversationId: string, dto: UpdateGroupDto) {
    const member = await this.requireMembership(userId, conversationId);
    if (member.conversation.type !== ConversationType.GROUP) {
      throw new BadRequestException('Only group conversations can be edited.');
    }
    this.requireAdminRole(member.role);

    const updated = await this.prisma.conversation.update({
      where: { id: conversationId },
      data: {
        ...(dto.title !== undefined ? { title: dto.title.trim() } : {}),
        ...(dto.description !== undefined
          ? { description: dto.description.trim() || null }
          : {}),
      },
      include: this.conversationInclude(),
    });

    this.realtime.emitToConversation(conversationId, 'conversation:updated', {
      conversationId,
      title: updated.title,
      description: updated.description,
    });

    return this.formatConversation(updated, userId, 0);
  }

  async addGroupMembers(
    userId: string,
    conversationId: string,
    dto: AddGroupMembersDto,
  ) {
    const member = await this.requireMembership(userId, conversationId);
    if (member.conversation.type !== ConversationType.GROUP) {
      throw new BadRequestException('Cannot add members to a direct chat.');
    }
    this.requireAdminRole(member.role);

    const blocks = await this.prisma.userBlock.findMany({
      where: {
        OR: [{ blockerId: userId }, { blockedId: userId }],
      },
      select: { blockerId: true, blockedId: true },
    });
    const blockedIds = new Set(
      blocks.map((b) => (b.blockerId === userId ? b.blockedId : b.blockerId)),
    );
    const allowedMemberIds = Array.from(new Set(dto.member_ids)).filter(
      (id) => id !== userId && !blockedIds.has(id),
    );
    const validUsers = await this.prisma.user.findMany({
      where: { id: { in: allowedMemberIds }, isGuest: false },
      select: { id: true },
    });

    await this.prisma.conversationMember.createMany({
      data: validUsers.map((u) => ({
        conversationId,
        userId: u.id,
        role: ConversationRole.MEMBER,
      })),
      skipDuplicates: true,
    });

    const conv = await this.prisma.conversation.findUnique({
      where: { id: conversationId },
      include: this.conversationInclude(),
    });
    return this.formatConversation(conv!, userId, 0);
  }

  async updateMemberRole(
    userId: string,
    conversationId: string,
    targetUserId: string,
    dto: UpdateMemberRoleDto,
  ) {
    const member = await this.requireMembership(userId, conversationId);
    if (member.role !== ConversationRole.OWNER) {
      throw new ForbiddenException('Only the group owner can change roles.');
    }
    try {
      await this.prisma.conversationMember.update({
        where: {
          conversationId_userId: { conversationId, userId: targetUserId },
        },
        data: { role: dto.role },
      });
    } catch (err) {
      if (
        err instanceof Prisma.PrismaClientKnownRequestError &&
        err.code === 'P2025'
      ) {
        throw new NotFoundException('Group member not found.');
      }
      throw err;
    }
    return { updated: true, user_id: targetUserId, role: dto.role };
  }

  async removeMember(
    userId: string,
    conversationId: string,
    targetUserId: string,
  ) {
    const member = await this.requireMembership(userId, conversationId);
    if (member.conversation.type !== ConversationType.GROUP) {
      throw new BadRequestException('Cannot remove members from a direct chat.');
    }
    if (userId !== targetUserId) {
      this.requireAdminRole(member.role);
    }

    const target = await this.prisma.conversationMember.findUnique({
      where: {
        conversationId_userId: { conversationId, userId: targetUserId },
      },
      select: { id: true, role: true },
    });
    if (!target) {
      throw new NotFoundException('Group member not found.');
    }
    if (target.role === ConversationRole.OWNER && userId !== targetUserId) {
      throw new ForbiddenException('Cannot remove the group owner.');
    }

    await this.prisma.conversationMember.deleteMany({
      where: { conversationId, userId: targetUserId },
    });

    return { removed: true, user_id: targetUserId };
  }

  async getMessages(
    userId: string,
    conversationId: string,
    limit = 40,
    before?: string,
  ) {
    await this.requireMembership(userId, conversationId);
    const take = Math.min(Math.max(limit, 1), 100);
    const beforeDate = before ? new Date(before) : undefined;

    const messages = await this.prisma.message.findMany({
      where: {
        conversationId,
        deletedAt: null,
        ...(beforeDate && !Number.isNaN(beforeDate.getTime())
          ? { createdAt: { lt: beforeDate } }
          : {}),
      },
      include: {
        sender: { select: { id: true, displayName: true } },
        receipts: { select: { userId: true, deliveredAt: true, readAt: true } },
      },
      orderBy: { createdAt: 'desc' },
      take,
    });

    return {
      items: messages.reverse().map((msg) => this.formatMessage(msg, userId)),
      has_more: messages.length === take,
    };
  }

  async sendMessage(
    userId: string,
    conversationId: string,
    dto: SendMessageDto,
  ) {
    const membership = await this.requireMembership(userId, conversationId);

    if (membership.conversation.type === ConversationType.DIRECT) {
      const otherMember = await this.prisma.conversationMember.findFirst({
        where: { conversationId, userId: { not: userId } },
        select: { userId: true },
      });
      if (otherMember) {
        const block = await this.prisma.userBlock.findFirst({
          where: {
            OR: [
              { blockerId: userId, blockedId: otherMember.userId },
              { blockerId: otherMember.userId, blockedId: userId },
            ],
          },
          select: { id: true },
        });
        if (block) {
          throw new ForbiddenException('Cannot send messages to this user.');
        }
      }
    }

    if (dto.client_msg_id) {
      const existing = await this.prisma.message.findUnique({
        where: {
          conversationId_clientMsgId: {
            conversationId,
            clientMsgId: dto.client_msg_id,
          },
        },
        include: {
          sender: { select: { id: true, displayName: true } },
          receipts: { select: { userId: true, deliveredAt: true, readAt: true } },
        },
      });
      if (existing) return this.formatMessage(existing, userId);
    }

    let message;
    try {
      message = await this.prisma.message.create({
        data: {
          conversationId,
          senderId: userId,
          type: dto.type ?? MessageType.TEXT,
          body: dto.body.trim(),
          clientMsgId: dto.client_msg_id ?? null,
        },
        include: {
          sender: { select: { id: true, displayName: true } },
          receipts: { select: { userId: true, deliveredAt: true, readAt: true } },
        },
      });
    } catch (err) {
      if (
        dto.client_msg_id &&
        err instanceof Prisma.PrismaClientKnownRequestError &&
        err.code === 'P2002'
      ) {
        const duplicate = await this.prisma.message.findUnique({
          where: {
            conversationId_clientMsgId: {
              conversationId,
              clientMsgId: dto.client_msg_id,
            },
          },
          include: {
            sender: { select: { id: true, displayName: true } },
            receipts: { select: { userId: true, deliveredAt: true, readAt: true } },
          },
        });
        if (duplicate) return this.formatMessage(duplicate, userId);
      }
      throw err;
    }

    await this.prisma.conversation.update({
      where: { id: conversationId },
      data: { lastMessageAt: message.createdAt },
    });

    await this.prisma.conversationMember.update({
      where: { id: membership.id },
      data: { lastReadAt: message.createdAt },
    });

    const formatted = this.formatMessage(message, userId);
    this.realtime.emitToConversation(conversationId, 'message:new', {
      conversation_id: conversationId,
      message: formatted,
    });

    const otherMembers = await this.prisma.conversationMember.findMany({
      where: { conversationId, userId: { not: userId }, muted: false },
      select: { userId: true },
    });
    const recipientIds = otherMembers.map((m) => m.userId);
    if (recipientIds.length > 0) {
      const isGroup = membership.conversation.type === ConversationType.GROUP;
      await this.notifications.notifyUsers({
        userIds: recipientIds,
        type: isGroup
          ? NotificationType.GROUP_MESSAGE
          : NotificationType.PRIVATE_MESSAGE,
        title: isGroup
          ? membership.conversation.title || 'Group Message'
          : message.sender.displayName,
        body: isGroup
          ? `${message.sender.displayName}: ${message.body.slice(0, 120)}`
          : message.body.slice(0, 140),
        channelId: 'walking_together_messages',
        data: {
          conversationId,
          messageId: message.id,
          screen: 'chat',
        },
        highPriority: true,
        localization: {
          key: isGroup ? 'group_message' : 'private_message',
          params: {
            groupTitle: membership.conversation.title || '',
            senderName: message.sender.displayName,
            preview: message.body.slice(0, isGroup ? 120 : 140),
          },
        },
      });
    }

    return formatted;
  }

  async markConversationRead(userId: string, conversationId: string) {
    const member = await this.requireMembership(userId, conversationId);
    const now = new Date();

    await this.prisma.conversationMember.update({
      where: { id: member.id },
      data: { lastReadAt: now },
    });

    const unreadMessages = await this.prisma.message.findMany({
      where: {
        conversationId,
        senderId: { not: userId },
        deletedAt: null,
        createdAt: { gt: member.lastReadAt ?? new Date(0) },
      },
      select: { id: true },
      take: 100,
    });

    if (unreadMessages.length > 0) {
      await Promise.all(
        unreadMessages.map((msg) =>
          this.prisma.messageReceipt.upsert({
            where: {
              messageId_userId: { messageId: msg.id, userId },
            },
            update: { readAt: now, deliveredAt: now },
            create: {
              messageId: msg.id,
              userId,
              deliveredAt: now,
              readAt: now,
            },
          }),
        ),
      );

      this.realtime.emitToConversation(conversationId, 'message:read', {
        conversation_id: conversationId,
        user_id: userId,
        read_at: now.toISOString(),
      });
    }

    return { conversation_id: conversationId, read_at: now.toISOString() };
  }

  private async requireMembership(userId: string, conversationId: string) {
    const membership = await this.prisma.conversationMember.findUnique({
      where: {
        conversationId_userId: { conversationId, userId },
      },
      include: { conversation: true },
    });
    if (!membership) {
      throw new ForbiddenException('You are not a member of this conversation.');
    }
    return membership;
  }

  private requireAdminRole(role: ConversationRole) {
    if (role !== ConversationRole.OWNER && role !== ConversationRole.ADMIN) {
      throw new ForbiddenException('Group admin permission required.');
    }
  }

  private conversationInclude() {
    return {
      members: {
        include: {
          user: {
            select: {
              id: true,
              displayName: true,
              username: true,
              level: true,
              lastSeenAt: true,
              showOnlineStatus: true,
              showLastSeen: true,
            },
          },
        },
      },
      messages: {
        where: { deletedAt: null },
        orderBy: { createdAt: 'desc' as const },
        take: 1,
        include: {
          sender: { select: { id: true, displayName: true } },
        },
      },
    };
  }

  private formatConversation(conv: any, currentUserId: string, unreadCount: number) {
    const otherMember =
      conv.type === ConversationType.DIRECT
        ? conv.members.find((m: any) => m.userId !== currentUserId)?.user
        : null;
    const lastMessage = conv.messages?.[0] ?? null;

    return {
      id: conv.id,
      type: conv.type,
      title:
        conv.type === ConversationType.GROUP
          ? conv.title ?? 'Group Chat'
          : otherMember?.displayName ?? 'Runner',
      description: conv.description ?? null,
      unread_count: unreadCount,
      member_count: conv.members.length,
      members: conv.members.map((m: any) => ({
        user_id: m.userId,
        display_name: m.user.displayName,
        username: m.user.username ?? null,
        level: m.user.level,
        role: m.role,
        online: m.user.showOnlineStatus
          ? this.realtime.isUserOnline(m.userId)
          : false,
        last_seen_at: m.user.showLastSeen
          ? (m.user.lastSeenAt?.toISOString() ?? null)
          : null,
      })),
      last_message: lastMessage
        ? {
            id: lastMessage.id,
            sender_id: lastMessage.senderId,
            sender_name: lastMessage.sender.displayName,
            type: lastMessage.type,
            body: lastMessage.body,
            created_at: lastMessage.createdAt.toISOString(),
          }
        : null,
      updated_at: conv.updatedAt.toISOString(),
    };
  }

  private formatMessage(msg: any, currentUserId: string) {
    const otherReceipts = (msg.receipts ?? []).filter(
      (r: any) => r.userId !== msg.senderId,
    );
    const status = otherReceipts.some((r: any) => r.readAt)
      ? 'READ'
      : otherReceipts.some((r: any) => r.deliveredAt)
        ? 'DELIVERED'
        : 'SENT';

    return {
      id: msg.id,
      conversation_id: msg.conversationId,
      sender_id: msg.senderId,
      sender_name: msg.sender?.displayName ?? 'Runner',
      type: msg.type,
      body: msg.body,
      status,
      is_mine: msg.senderId === currentUserId,
      client_msg_id: msg.clientMsgId ?? null,
      created_at: msg.createdAt.toISOString(),
    };
  }
}

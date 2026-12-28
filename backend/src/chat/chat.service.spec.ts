import { BadRequestException, ForbiddenException, NotFoundException } from '@nestjs/common';
import { ConversationRole, ConversationType, MessageType, Prisma } from '@prisma/client';
import { ChatService } from './chat.service';

describe('ChatService', () => {
  it('prevents starting a direct conversation with yourself', async () => {
    const service = new ChatService(
      {} as any,
      { emitToConversation: jest.fn() } as any,
      { notifyUsers: jest.fn() } as any,
    );
    await expect(
      service.createOrGetDirectConversation('u1', { target_user_id: 'u1' }),
    ).rejects.toThrow(BadRequestException);
  });

  it('denies reading messages for non-members', async () => {
    const prismaMock = {
      conversationMember: {
        findUnique: jest.fn().mockResolvedValue(null),
      },
    };
    const service = new ChatService(
      prismaMock as any,
      { emitToConversation: jest.fn() } as any,
      { notifyUsers: jest.fn() } as any,
    );
    await expect(service.getMessages('stranger', 'conv-1')).rejects.toThrow(
      ForbiddenException,
    );
  });

  it('delivers message, broadcasts via Socket.IO, and triggers push notification', async () => {
    const emitToConversation = jest.fn();
    const notifyUsers = jest.fn().mockResolvedValue(undefined);
    const now = new Date();
    const prismaMock = {
      conversationMember: {
        findUnique: jest.fn().mockResolvedValue({
          id: 'mem-1',
          userId: 'u1',
          role: ConversationRole.MEMBER,
          conversation: {
            id: 'conv-1',
            type: ConversationType.DIRECT,
            title: null,
          },
        }),
        findFirst: jest.fn().mockResolvedValue({ userId: 'u2' }),
        update: jest.fn().mockResolvedValue({}),
        findMany: jest.fn().mockResolvedValue([{ userId: 'u2' }]),
      },
      userBlock: {
        findFirst: jest.fn().mockResolvedValue(null),
      },
      message: {
        findUnique: jest.fn().mockResolvedValue(null),
        create: jest.fn().mockResolvedValue({
          id: 'msg-1',
          conversationId: 'conv-1',
          senderId: 'u1',
          type: MessageType.TEXT,
          body: 'Ready for a 5K?',
          clientMsgId: 'c1',
          createdAt: now,
          sender: { id: 'u1', displayName: 'Alex' },
          receipts: [],
        }),
      },
      conversation: {
        update: jest.fn().mockResolvedValue({}),
      },
    };

    const service = new ChatService(
      prismaMock as any,
      { emitToConversation } as any,
      { notifyUsers } as any,
    );

    const msg = await service.sendMessage('u1', 'conv-1', {
      body: 'Ready for a 5K?',
      client_msg_id: 'c1',
    });

    expect(msg.body).toBe('Ready for a 5K?');
    expect(msg.is_mine).toBe(true);
    expect(emitToConversation).toHaveBeenCalledWith(
      'conv-1',
      'message:new',
      expect.objectContaining({ conversation_id: 'conv-1' }),
    );
    expect(notifyUsers).toHaveBeenCalledWith(
      expect.objectContaining({ userIds: ['u2'] }),
    );
  });

  it('rejects sending direct messages when a block exists between participants', async () => {
    const prismaMock = {
      conversationMember: {
        findUnique: jest.fn().mockResolvedValue({
          id: 'mem-1',
          userId: 'u1',
          role: ConversationRole.MEMBER,
          conversation: {
            id: 'conv-1',
            type: ConversationType.DIRECT,
            title: null,
          },
        }),
        findFirst: jest.fn().mockResolvedValue({ userId: 'u2' }),
      },
      userBlock: {
        findFirst: jest.fn().mockResolvedValue({ id: 'blk-1' }),
      },
    };
    const service = new ChatService(
      prismaMock as any,
      { emitToConversation: jest.fn() } as any,
      { notifyUsers: jest.fn() } as any,
    );
    await expect(
      service.sendMessage('u1', 'conv-1', { body: 'Hi', client_msg_id: 'c2' }),
    ).rejects.toThrow(ForbiddenException);
  });

  it('prevents an admin from removing the group owner', async () => {
    const prismaMock = {
      conversationMember: {
        findUnique: jest
          .fn()
          .mockResolvedValueOnce({
            id: 'mem-admin',
            userId: 'admin-1',
            role: ConversationRole.ADMIN,
            conversation: { id: 'grp-1', type: ConversationType.GROUP },
          })
          .mockResolvedValueOnce({
            id: 'mem-owner',
            role: ConversationRole.OWNER,
          }),
        deleteMany: jest.fn(),
      },
    };
    const service = new ChatService(
      prismaMock as any,
      { emitToConversation: jest.fn() } as any,
      { notifyUsers: jest.fn() } as any,
    );
    await expect(
      service.removeMember('admin-1', 'grp-1', 'owner-1'),
    ).rejects.toThrow(ForbiddenException);
    expect(prismaMock.conversationMember.deleteMany).not.toHaveBeenCalled();
  });

  it('returns NotFoundException when updating role for a non-member', async () => {
    const prismaMock = {
      conversationMember: {
        findUnique: jest.fn().mockResolvedValue({
          id: 'mem-owner',
          userId: 'owner-1',
          role: ConversationRole.OWNER,
          conversation: { id: 'grp-1', type: ConversationType.GROUP },
        }),
        update: jest.fn().mockRejectedValue(
          new Prisma.PrismaClientKnownRequestError('Record not found', {
            code: 'P2025',
            clientVersion: '5.22.0',
          }),
        ),
      },
    };
    const service = new ChatService(
      prismaMock as any,
      { emitToConversation: jest.fn() } as any,
      { notifyUsers: jest.fn() } as any,
    );
    await expect(
      service.updateMemberRole('owner-1', 'grp-1', 'missing-user', {
        role: ConversationRole.ADMIN,
      }),
    ).rejects.toThrow(NotFoundException);
  });
});

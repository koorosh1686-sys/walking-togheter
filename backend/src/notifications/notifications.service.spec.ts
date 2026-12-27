import { NotFoundException } from '@nestjs/common';
import { NotificationType } from '@prisma/client';
import { NotificationsService } from './notifications.service';

describe('NotificationsService (PostgreSQL + Socket.IO)', () => {
  function makeDeps() {
    const prisma = {
      user: { findMany: jest.fn().mockResolvedValue([]) },
      notification: {
        findMany: jest.fn(),
        count: jest.fn(),
        findFirst: jest.fn(),
        update: jest.fn(),
        updateMany: jest.fn(),
        create: jest.fn(),
      },
    };
    const realtime = {
      emitToUser: jest.fn(),
    };
    const service = new NotificationsService(prisma as any, realtime as any);
    return { prisma, realtime, service };
  }

  it('lists unread notifications and unread count strictly scoped to user', async () => {
    const { prisma, service } = makeDeps();
    const now = new Date('2026-12-27T00:00:00Z');
    prisma.notification.findMany.mockResolvedValue([
      {
        id: 'n-1',
        type: NotificationType.FRIEND_INVITE,
        title: 'New Invite',
        body: 'Sara invited you',
        data: { channelId: 'friends' },
        isRead: false,
        createdAt: now,
      },
    ]);
    prisma.notification.count.mockResolvedValueOnce(1).mockResolvedValueOnce(1);

    const res = await service.listUnreadNotifications('u-1', 25);
    expect(prisma.notification.findMany).toHaveBeenCalledWith(
      expect.objectContaining({
        where: { userId: 'u-1', isRead: false },
        take: 25,
      }),
    );
    expect(res.unread_count).toBe(1);
    expect(res.items[0]).toEqual({
      id: 'n-1',
      type: NotificationType.FRIEND_INVITE,
      title: 'New Invite',
      body: 'Sara invited you',
      data: { channelId: 'friends' },
      is_read: false,
      created_at: now.toISOString(),
    });
  });

  it('persists notifications in PostgreSQL and emits saved record via Socket.IO', async () => {
    const { prisma, realtime, service } = makeDeps();
    const createdAt = new Date('2026-12-27T01:00:00Z');
    prisma.notification.create.mockResolvedValue({
      id: 'saved-1',
      userId: 'u-2',
      type: NotificationType.PRIVATE_MESSAGE,
      title: 'Ali',
      body: 'Ready to walk?',
      data: { conversationId: 'c-1', channelId: 'chat_messages' },
      isRead: false,
      createdAt,
    });

    await service.notifyUsers({
      userIds: ['u-2', 'u-2', ''],
      type: NotificationType.PRIVATE_MESSAGE,
      title: 'Ali',
      body: 'Ready to walk?',
      channelId: 'chat_messages',
      data: { conversationId: 'c-1' },
    });

    expect(prisma.notification.create).toHaveBeenCalledTimes(1);
    expect(realtime.emitToUser).toHaveBeenCalledWith('u-2', 'notification:new', {
      id: 'saved-1',
      type: NotificationType.PRIVATE_MESSAGE,
      title: 'Ali',
      body: 'Ready to walk?',
      data: { conversationId: 'c-1', channelId: 'chat_messages' },
      is_read: false,
      created_at: createdAt.toISOString(),
    });
  });

  it('enforces ownership on markRead and updates all unread rows on markAllRead', async () => {
    const { prisma, service } = makeDeps();
    prisma.notification.findFirst.mockResolvedValueOnce(null);
    await expect(service.markRead('u-1', 'other-users-note')).rejects.toThrow(NotFoundException);

    prisma.notification.findFirst.mockResolvedValueOnce({ id: 'n-2' });
    prisma.notification.update.mockResolvedValueOnce({});
    await expect(service.markRead('u-1', 'n-2')).resolves.toEqual({ id: 'n-2', is_read: true });

    prisma.notification.updateMany.mockResolvedValueOnce({ count: 3 });
    await expect(service.markAllRead('u-1')).resolves.toEqual({ updated_count: 3 });
  });
});

import { Injectable, NotFoundException } from '@nestjs/common';
import { NotificationType, Prisma } from '@prisma/client';
import {
  normalizeLocale,
  NotificationTemplateKey,
  renderNotification,
  SupportedLocale,
} from '../i18n/locales';
import { PrismaService } from '../prisma/prisma.service';
import { RealtimeGateway } from '../realtime/realtime.gateway';

@Injectable()
export class NotificationsService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly realtime: RealtimeGateway,
  ) {}

  async listNotifications(
    userId: string,
    page = 1,
    limit = 30,
    unreadOnly = false,
  ) {
    const safePage = Math.max(1, page);
    const safeLimit = Math.min(Math.max(1, limit), 100);
    const skip = (safePage - 1) * safeLimit;
    const where = unreadOnly ? { userId, isRead: false } : { userId };

    const [items, total, unreadCount] = await Promise.all([
      this.prisma.notification.findMany({
        where,
        orderBy: { createdAt: 'desc' },
        skip,
        take: safeLimit,
      }),
      this.prisma.notification.count({ where }),
      this.prisma.notification.count({ where: { userId, isRead: false } }),
    ]);

    return {
      items: items.map((n) => ({
        id: n.id,
        type: n.type,
        title: n.title,
        body: n.body,
        data: n.data,
        is_read: n.isRead,
        created_at: n.createdAt.toISOString(),
      })),
      unread_count: unreadCount,
      page: safePage,
      limit: safeLimit,
      total,
    };
  }

  async listUnreadNotifications(userId: string, limit = 50) {
    return this.listNotifications(userId, 1, limit, true);
  }

  async markRead(userId: string, notificationId: string) {
    const existing = await this.prisma.notification.findFirst({
      where: { id: notificationId, userId },
      select: { id: true },
    });
    if (!existing) {
      throw new NotFoundException('Notification not found.');
    }
    await this.prisma.notification.update({
      where: { id: notificationId },
      data: { isRead: true },
    });
    return { id: notificationId, is_read: true };
  }

  async markAllRead(userId: string) {
    const result = await this.prisma.notification.updateMany({
      where: { userId, isRead: false },
      data: { isRead: true },
    });
    return { updated_count: result.count };
  }

  async notifyUsers(params: {
    userIds: string[];
    type: NotificationType;
    title: string;
    body: string;
    channelId: string;
    data: Record<string, string>;
    highPriority?: boolean;
    localization?: {
      key: NotificationTemplateKey;
      params?: Record<string, string>;
    };
  }) {
    const uniqueUserIds = Array.from(new Set(params.userIds.filter(Boolean)));
    if (uniqueUserIds.length === 0) return;

    const userLocales = new Map<string, SupportedLocale>();
    if (params.localization) {
      const recipients = await this.prisma.user.findMany({
        where: { id: { in: uniqueUserIds } },
        select: { id: true, preferredLocale: true },
      });
      for (const recipient of recipients) {
        userLocales.set(recipient.id, normalizeLocale(recipient.preferredLocale));
      }
    }

    const resolveContent = (userId: string) => {
      if (!params.localization) {
        return { title: params.title, body: params.body, locale: 'en' as SupportedLocale };
      }
      const locale = userLocales.get(userId) ?? 'en';
      const rendered = renderNotification(
        locale,
        params.localization.key,
        params.localization.params ?? {},
      );
      return { ...rendered, locale };
    };

    // Persist each notification in PostgreSQL and emit the saved record over Socket.IO.
    await Promise.all(
      uniqueUserIds.map(async (userId) => {
        const content = resolveContent(userId);
        const saved = await this.prisma.notification.create({
          data: {
            userId,
            type: params.type,
            title: content.title.slice(0, 160),
            body: content.body.slice(0, 500),
            data: {
              ...params.data,
              channelId: params.channelId,
            } as Prisma.InputJsonValue,
          },
        });

        this.realtime.emitToUser(userId, 'notification:new', {
          id: saved.id,
          type: saved.type,
          title: saved.title,
          body: saved.body,
          data: saved.data,
          is_read: saved.isRead,
          created_at: saved.createdAt.toISOString(),
        });
      }),
    );
  }
}

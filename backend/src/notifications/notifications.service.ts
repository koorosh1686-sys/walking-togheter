import { Injectable, Logger, NotFoundException } from '@nestjs/common';
import { NotificationType, Prisma } from '@prisma/client';
import { FirebaseAdminService } from '../firebase/firebase-admin.service';
import {
  normalizeLocale,
  NotificationTemplateKey,
  renderNotification,
  SupportedLocale,
} from '../i18n/locales';
import { PrismaService } from '../prisma/prisma.service';
import { RealtimeGateway } from '../realtime/realtime.gateway';
import { RegisterDeviceTokenDto } from './dto/notifications.dto';

@Injectable()
export class NotificationsService {
  private readonly logger = new Logger(NotificationsService.name);

  constructor(
    private readonly prisma: PrismaService,
    private readonly firebaseAdmin: FirebaseAdminService,
    private readonly realtime: RealtimeGateway,
  ) {}

  async registerDevice(userId: string, dto: RegisterDeviceTokenDto) {
    const token = dto.token.trim();
    const record = await this.prisma.deviceToken.upsert({
      where: { token },
      update: {
        userId,
        platform: dto.platform ?? 'android',
        deviceName: dto.device_name?.trim() || null,
      },
      create: {
        userId,
        token,
        platform: dto.platform ?? 'android',
        deviceName: dto.device_name?.trim() || null,
      },
    });
    return {
      id: record.id,
      platform: record.platform,
      device_name: record.deviceName,
      updated_at: record.updatedAt.toISOString(),
    };
  }

  async unregisterDevice(userId: string, token: string) {
    await this.prisma.deviceToken.deleteMany({
      where: { userId, token: token.trim() },
    });
    return { removed: true };
  }

  async clearAllUserDevices(userId: string) {
    await this.prisma.deviceToken.deleteMany({ where: { userId } });
  }

  async listNotifications(userId: string, page = 1, limit = 30) {
    const skip = (page - 1) * limit;
    const [items, total, unreadCount] = await Promise.all([
      this.prisma.notification.findMany({
        where: { userId },
        orderBy: { createdAt: 'desc' },
        skip,
        take: limit,
      }),
      this.prisma.notification.count({ where: { userId } }),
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
      page,
      limit,
      total,
    };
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

    const renderedByUser = new Map<
      string,
      { title: string; body: string; locale: SupportedLocale }
    >();
    for (const userId of uniqueUserIds) {
      renderedByUser.set(userId, resolveContent(userId));
    }

    await this.prisma.notification.createMany({
      data: uniqueUserIds.map((userId) => {
        const content = renderedByUser.get(userId)!;
        return {
          userId,
          type: params.type,
          title: content.title.slice(0, 160),
          body: content.body.slice(0, 500),
          data: params.data as Prisma.InputJsonValue,
        };
      }),
    });

    for (const userId of uniqueUserIds) {
      const content = renderedByUser.get(userId)!;
      this.realtime.emitToUser(userId, 'notification:new', {
        type: params.type,
        title: content.title,
        body: content.body,
        data: params.data,
      });
    }

    const tokenRows = await this.prisma.deviceToken.findMany({
      where: { userId: { in: uniqueUserIds } },
      select: { userId: true, token: true },
    });
    if (tokenRows.length === 0) return;

    // Group tokens by recipient locale so each device gets its localized push copy.
    const groups = new Map<
      string,
      { title: string; body: string; tokens: string[] }
    >();
    for (const row of tokenRows) {
      const content = renderedByUser.get(row.userId) ?? {
        title: params.title,
        body: params.body,
        locale: 'en' as SupportedLocale,
      };
      const groupKey = content.locale;
      const existing = groups.get(groupKey);
      if (existing) {
        existing.tokens.push(row.token);
      } else {
        groups.set(groupKey, {
          title: content.title,
          body: content.body,
          tokens: [row.token],
        });
      }
    }

    const invalidTokens: string[] = [];
    for (const [, group] of groups) {
      const result = await this.firebaseAdmin.sendMulticastPush({
        tokens: group.tokens,
        title: group.title,
        body: group.body,
        channelId: params.channelId,
        data: {
          ...params.data,
          notificationType: params.type,
        },
        highPriority: params.highPriority,
      });
      invalidTokens.push(...result.invalidTokens);
    }

    if (invalidTokens.length > 0) {
      await this.prisma.deviceToken
        .deleteMany({
          where: { token: { in: invalidTokens } },
        })
        .catch((err) => this.logger.warn(`Token cleanup failed: ${err.message}`));
    }
  }
}

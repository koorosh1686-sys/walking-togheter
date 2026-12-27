import {
  ForbiddenException,
  Injectable,
  NotFoundException,
  ServiceUnavailableException,
} from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import {
  CallParticipantStatus,
  CallStatus,
  CallType,
  ConversationType,
  NotificationType,
} from '@prisma/client';
import * as crypto from 'crypto';
import { AccessToken } from 'livekit-server-sdk';
import { NotificationsService } from '../notifications/notifications.service';
import { PrismaService } from '../prisma/prisma.service';
import { RealtimeGateway } from '../realtime/realtime.gateway';
import { StartCallDto } from './dto/calls.dto';

@Injectable()
export class CallsService {
  constructor(
    private readonly prisma: PrismaService,
    private readonly configService: ConfigService,
    private readonly realtime: RealtimeGateway,
    private readonly notifications: NotificationsService,
  ) {}

  isLiveKitConfigured(): boolean {
    return Boolean(
      this.configService.get<string>('LIVEKIT_URL')?.trim() &&
        this.configService.get<string>('LIVEKIT_API_KEY')?.trim() &&
        this.configService.get<string>('LIVEKIT_API_SECRET')?.trim(),
    );
  }

  async startCall(userId: string, dto: StartCallDto) {
    this.assertLiveKitConfigured();

    const membership = await this.prisma.conversationMember.findUnique({
      where: {
        conversationId_userId: {
          conversationId: dto.conversation_id,
          userId,
        },
      },
      include: {
        user: { select: { id: true, displayName: true } },
        conversation: {
          include: {
            members: { select: { userId: true } },
          },
        },
      },
    });
    if (!membership) {
      throw new ForbiddenException('You are not a member of this conversation.');
    }

    const isGroup = membership.conversation.type === ConversationType.GROUP;
    const roomName = `wt-${dto.conversation_id.slice(0, 8)}-${crypto
      .randomBytes(6)
      .toString('hex')}`;
    const inviteeIds = membership.conversation.members
      .map((m) => m.userId)
      .filter((id) => id !== userId);

    if (!isGroup && inviteeIds.length > 0) {
      const blocked = await this.prisma.userBlock.findFirst({
        where: {
          OR: [
            { blockerId: userId, blockedId: { in: inviteeIds } },
            { blockerId: { in: inviteeIds }, blockedId: userId },
          ],
        },
        select: { id: true },
      });
      if (blocked) {
        throw new ForbiddenException('You cannot call this user.');
      }
    }

    const session = await this.prisma.callSession.create({
      data: {
        conversationId: dto.conversation_id,
        initiatorId: userId,
        roomName,
        type: dto.type,
        isGroup,
        status: CallStatus.RINGING,
        participants: {
          create: [
            {
              userId,
              status: CallParticipantStatus.JOINED,
              joinedAt: new Date(),
            },
            ...inviteeIds.map((id) => ({
              userId: id,
              status: CallParticipantStatus.INVITED,
            })),
          ],
        },
      },
      include: {
        participants: {
          include: {
            user: { select: { id: true, displayName: true } },
          },
        },
      },
    });

    const token = await this.createParticipantToken({
      roomName: session.roomName,
      identity: userId,
      name: membership.user.displayName,
      canPublish: true,
    });

    const notificationType = isGroup
      ? NotificationType.GROUP_CALL
      : dto.type === CallType.VIDEO
        ? NotificationType.INCOMING_VIDEO_CALL
        : NotificationType.INCOMING_AUDIO_CALL;

    const callPayload = {
      call_id: session.id,
      conversation_id: dto.conversation_id,
      room_name: session.roomName,
      type: session.type,
      is_group: isGroup,
      initiator_id: userId,
      initiator_name: membership.user.displayName,
      title: isGroup
        ? membership.conversation.title || 'Group Call'
        : membership.user.displayName,
    };

    for (const targetId of inviteeIds) {
      this.realtime.emitToUser(targetId, 'call:incoming', callPayload);
    }

    if (inviteeIds.length > 0) {
      await this.notifications.notifyUsers({
        userIds: inviteeIds,
        type: notificationType,
        title: isGroup
          ? `${membership.conversation.title || 'Group'} ${dto.type.toLowerCase()} call`
          : `Incoming ${dto.type.toLowerCase()} call`,
        body: `${membership.user.displayName} is calling you on Walking Together.`,
        channelId: 'walking_together_calls',
        data: {
          callId: session.id,
          conversationId: dto.conversation_id,
          callType: dto.type,
          isGroup: String(isGroup),
          callerName: membership.user.displayName,
          screen: 'call',
        },
        highPriority: true,
        localization: {
          key: isGroup
            ? 'group_call'
            : dto.type === CallType.VIDEO
              ? 'incoming_call_video'
              : 'incoming_call_audio',
          params: {
            groupTitle: membership.conversation.title || '',
            callerName: membership.user.displayName,
          },
        },
      });
    }

    return {
      call: this.formatCall(session),
      livekit_url: this.configService.getOrThrow<string>('LIVEKIT_URL'),
      token,
    };
  }

  async acceptCall(userId: string, callId: string) {
    this.assertLiveKitConfigured();

    const participant = await this.prisma.callParticipant.findUnique({
      where: { callId_userId: { callId, userId } },
      include: {
        user: { select: { id: true, displayName: true } },
        call: true,
      },
    });
    if (!participant) {
      throw new ForbiddenException('You are not invited to this call.');
    }
    if (
      participant.call.status === CallStatus.ENDED ||
      participant.call.status === CallStatus.REJECTED ||
      participant.call.status === CallStatus.MISSED
    ) {
      throw new NotFoundException('This call has already ended.');
    }

    const now = new Date();
    await this.prisma.$transaction([
      this.prisma.callParticipant.update({
        where: { id: participant.id },
        data: { status: CallParticipantStatus.JOINED, joinedAt: now },
      }),
      this.prisma.callSession.update({
        where: { id: callId },
        data: {
          status: CallStatus.ACTIVE,
          answeredAt: participant.call.answeredAt ?? now,
        },
      }),
    ]);

    const token = await this.createParticipantToken({
      roomName: participant.call.roomName,
      identity: userId,
      name: participant.user.displayName,
      canPublish: true,
    });

    const updatedCall = await this.prisma.callSession.findUnique({
      where: { id: callId },
      include: {
        participants: {
          include: {
            user: { select: { id: true, displayName: true } },
          },
        },
      },
    });

    for (const p of updatedCall?.participants ?? []) {
      if (p.userId !== userId) {
        this.realtime.emitToUser(p.userId, 'call:accepted', {
          call_id: callId,
          user_id: userId,
          display_name: participant.user.displayName,
        });
      }
    }

    return {
      call: this.formatCall(updatedCall!),
      livekit_url: this.configService.getOrThrow<string>('LIVEKIT_URL'),
      token,
    };
  }

  async rejectCall(userId: string, callId: string) {
    const participant = await this.prisma.callParticipant.findUnique({
      where: { callId_userId: { callId, userId } },
      include: { call: { include: { participants: true } } },
    });
    if (!participant) {
      throw new ForbiddenException('You are not invited to this call.');
    }
    const terminalStatuses: CallStatus[] = [
      CallStatus.ENDED,
      CallStatus.REJECTED,
      CallStatus.MISSED,
    ];
    if (terminalStatuses.includes(participant.call.status)) {
      return { call_id: callId, rejected: participant.call.status === CallStatus.REJECTED };
    }

    await this.prisma.callParticipant.update({
      where: { id: participant.id },
      data: { status: CallParticipantStatus.DECLINED, leftAt: new Date() },
    });

    const remainingActive = participant.call.participants.filter(
      (p) =>
        p.userId !== userId &&
        p.userId !== participant.call.initiatorId &&
        (p.status === CallParticipantStatus.INVITED ||
          p.status === CallParticipantStatus.JOINED),
    );

    if (!participant.call.isGroup || remainingActive.length === 0) {
      await this.prisma.callSession.update({
        where: { id: callId },
        data: { status: CallStatus.REJECTED, endedAt: new Date() },
      });
    }

    for (const p of participant.call.participants) {
      if (p.userId !== userId) {
        this.realtime.emitToUser(p.userId, 'call:rejected', {
          call_id: callId,
          user_id: userId,
        });
      }
    }

    return { call_id: callId, rejected: true };
  }

  async endCall(userId: string, callId: string) {
    const participant = await this.prisma.callParticipant.findUnique({
      where: { callId_userId: { callId, userId } },
      include: { call: { include: { participants: true } } },
    });
    if (!participant) {
      throw new ForbiddenException('You are not a participant of this call.');
    }
    const terminalStatuses: CallStatus[] = [
      CallStatus.ENDED,
      CallStatus.REJECTED,
      CallStatus.MISSED,
    ];
    if (terminalStatuses.includes(participant.call.status)) {
      return { call_id: callId, ended: true, session_ended: true };
    }

    const now = new Date();
    await this.prisma.callParticipant.update({
      where: { id: participant.id },
      data: { status: CallParticipantStatus.LEFT, leftAt: now },
    });

    const shouldEndEntireCall =
      !participant.call.isGroup ||
      participant.call.initiatorId === userId ||
      participant.call.participants.filter(
        (p) => p.userId !== userId && p.status === CallParticipantStatus.JOINED,
      ).length === 0;

    if (shouldEndEntireCall) {
      await this.prisma.callSession.update({
        where: { id: callId },
        data: { status: CallStatus.ENDED, endedAt: now },
      });
    }

    for (const p of participant.call.participants) {
      if (p.userId !== userId) {
        this.realtime.emitToUser(p.userId, 'call:ended', {
          call_id: callId,
          ended_by: userId,
          session_ended: shouldEndEntireCall,
        });
      }
    }

    return { call_id: callId, ended: true, session_ended: shouldEndEntireCall };
  }

  async getActiveCalls(userId: string) {
    const calls = await this.prisma.callSession.findMany({
      where: {
        status: { in: [CallStatus.RINGING, CallStatus.ACTIVE] },
        participants: { some: { userId } },
      },
      include: {
        participants: {
          include: {
            user: { select: { id: true, displayName: true } },
          },
        },
      },
      orderBy: { startedAt: 'desc' },
    });
    return calls.map((c) => this.formatCall(c));
  }

  async createParticipantToken(params: {
    roomName: string;
    identity: string;
    name: string;
    canPublish: boolean;
  }): Promise<string> {
    const apiKey = this.configService.getOrThrow<string>('LIVEKIT_API_KEY');
    const apiSecret = this.configService.getOrThrow<string>('LIVEKIT_API_SECRET');

    const at = new AccessToken(apiKey, apiSecret, {
      identity: params.identity,
      name: params.name,
      ttl: '15m',
    });
    at.addGrant({
      room: params.roomName,
      roomJoin: true,
      canPublish: params.canPublish,
      canSubscribe: true,
      canPublishData: true,
    });
    return at.toJwt();
  }

  private assertLiveKitConfigured() {
    if (!this.isLiveKitConfigured()) {
      throw new ServiceUnavailableException(
        'LiveKit credentials are not configured on the server. Set LIVEKIT_URL, LIVEKIT_API_KEY, and LIVEKIT_API_SECRET.',
      );
    }
  }

  private formatCall(call: any) {
    return {
      id: call.id,
      conversation_id: call.conversationId,
      initiator_id: call.initiatorId,
      room_name: call.roomName,
      type: call.type,
      is_group: call.isGroup,
      status: call.status,
      started_at: call.startedAt.toISOString(),
      answered_at: call.answeredAt?.toISOString() ?? null,
      ended_at: call.endedAt?.toISOString() ?? null,
      participants: (call.participants ?? []).map((p: any) => ({
        user_id: p.userId,
        display_name: p.user?.displayName ?? 'Runner',
        status: p.status,
      })),
    };
  }
}

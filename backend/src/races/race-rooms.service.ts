import {
  BadRequestException,
  ConflictException,
  ForbiddenException,
  Injectable,
  Logger,
  NotFoundException,
  Optional,
} from '@nestjs/common';
import {
  AntiCheatRiskLevel,
  ConversationRole,
  ConversationType,
  EvidenceReviewStatus,
  FriendshipStatus,
  NotificationType,
  Prisma,
  RaceInvitationStatus,
  RaceParticipantRole,
  RaceRoomStatus,
  RaceRoomVisibility,
  RaceType,
} from '@prisma/client';
import * as crypto from 'crypto';
import { AntiCheatService } from '../anti-cheat/anti-cheat.service';
import { RawTelemetryPoint } from '../anti-cheat/anti-cheat.types';
import { generateShortCode } from '../common/utils/code-generator.util';
import { calculateLevelProgress } from '../common/utils/level.util';
import { NotificationsService } from '../notifications/notifications.service';
import { PrismaService } from '../prisma/prisma.service';
import { RealtimeGateway } from '../realtime/realtime.gateway';
import { RedisService } from '../redis/redis.service';
import {
  CreateRaceRoomDto,
  CreateRoomInvitationsDto,
  RaceRoomSampleDto,
} from './dto/race-rooms.dto';

const ROOM_WAIT_TTL_MS = 20 * 60 * 1000;
const INVITE_TTL_MS = 10 * 60 * 1000;
const COUNTDOWN_SECONDS = 5;
const RAW_RETENTION_DAYS = 14;
const START_WINDOW_GRACE_MS = 2_000;
const END_WINDOW_GRACE_MS = 15_000;
const DISTANCE_TIE_EPSILON_METERS = 0.01;

export interface RankableParticipant {
  userId: string;
  validatedDistanceMeters: number;
  steps: number;
  disqualified: boolean;
  antiCheatRiskLevel?: AntiCheatRiskLevel | null;
}

export function getParticipantEligibilityTier(p: {
  disqualified: boolean;
  antiCheatRiskLevel?: AntiCheatRiskLevel | null;
}): number {
  if (p.disqualified || p.antiCheatRiskLevel === AntiCheatRiskLevel.DISQUALIFIED) {
    return 2;
  }
  if (p.antiCheatRiskLevel === AntiCheatRiskLevel.UNDER_REVIEW) {
    return 1;
  }
  return 0;
}

/**
 * Single authoritative ranking comparator shared between live standings,
 * room serialization, and final race results.
 *
 * 1. Eligibility tier: eligible < UNDER_REVIEW < DISQUALIFIED
 * 2. Server-validated GPS distance (meters), descending (0.01m epsilon)
 * 3. Tie-breaker ONLY when distances are tied within 0.01m: steps descending
 * 4. Final deterministic tie-breaker: userId ascending
 *
 * Steps are NEVER compared against another participant's distance.
 */
export function compareParticipantsByRank(
  a: RankableParticipant,
  b: RankableParticipant,
): number {
  const tierDiff = getParticipantEligibilityTier(a) - getParticipantEligibilityTier(b);
  if (tierDiff !== 0) return tierDiff;

  const distDiff = b.validatedDistanceMeters - a.validatedDistanceMeters;
  if (Math.abs(distDiff) > DISTANCE_TIE_EPSILON_METERS) {
    return distDiff;
  }

  const stepDiff = b.steps - a.steps;
  if (stepDiff !== 0) return stepDiff;

  return a.userId.localeCompare(b.userId);
}

const ROOM_INCLUDE = {
  creator: {
    select: {
      id: true,
      displayName: true,
      username: true,
      level: true,
      showOnlineStatus: true,
    },
  },
  participants: {
    where: { leftAt: null },
    include: {
      user: {
        select: {
          id: true,
          displayName: true,
          username: true,
          level: true,
          showOnlineStatus: true,
        },
      },
    },
    orderBy: { joinedAt: 'asc' as const },
  },
  invitations: {
    where: { status: RaceInvitationStatus.PENDING },
    include: {
      invitee: {
        select: {
          id: true,
          displayName: true,
          username: true,
          level: true,
        },
      },
    },
  },
} satisfies Prisma.RaceRoomInclude;

@Injectable()
export class RaceRoomsService {
  private readonly logger = new Logger(RaceRoomsService.name);

  constructor(
    private readonly prisma: PrismaService,
    private readonly antiCheat: AntiCheatService,
    private readonly notifications: NotificationsService,
    @Optional() private readonly realtime?: RealtimeGateway,
    @Optional() private readonly redis?: RedisService,
  ) {}

  async listPortalRooms(viewerId: string) {
    const [friendRows, blockRows] = await Promise.all([
      this.prisma.friendship.findMany({
        where: {
          status: FriendshipStatus.ACCEPTED,
          OR: [{ requesterId: viewerId }, { addresseeId: viewerId }],
        },
        select: { requesterId: true, addresseeId: true },
      }),
      this.prisma.userBlock.findMany({
        where: { OR: [{ blockerId: viewerId }, { blockedId: viewerId }] },
        select: { blockerId: true, blockedId: true },
      }),
    ]);

    const friendIds = friendRows.map((r) =>
      r.requesterId === viewerId ? r.addresseeId : r.requesterId,
    );
    const blockedIds = blockRows.map((r) =>
      r.blockerId === viewerId ? r.blockedId : r.blockerId,
    );

    const activeStatuses: RaceRoomStatus[] = [
      RaceRoomStatus.WAITING_FOR_PLAYERS,
      RaceRoomStatus.FULL,
      RaceRoomStatus.READY,
      RaceRoomStatus.COUNTDOWN,
      RaceRoomStatus.IN_PROGRESS,
    ];

    const rooms = await this.prisma.raceRoom.findMany({
      where: {
        status: { in: activeStatuses },
        ...(blockedIds.length > 0 ? { creatorId: { notIn: blockedIds } } : {}),
        OR: [
          { visibility: RaceRoomVisibility.PUBLIC, inviteOnly: false },
          ...(friendIds.length > 0
            ? [{ visibility: RaceRoomVisibility.FRIENDS_ONLY, creatorId: { in: friendIds } }]
            : []),
          { participants: { some: { userId: viewerId, leftAt: null } } },
          {
            invitations: {
              some: {
                inviteeId: viewerId,
                status: RaceInvitationStatus.PENDING,
                expiresAt: { gt: new Date() },
              },
            },
          },
        ],
      },
      include: ROOM_INCLUDE,
      orderBy: { createdAt: 'desc' },
      take: 40,
    });

    return rooms.map((r) => this.formatRoom(r));
  }

  async listMyRooms(userId: string) {
    const rooms = await this.prisma.raceRoom.findMany({
      where: {
        participants: { some: { userId } },
      },
      include: ROOM_INCLUDE,
      orderBy: { updatedAt: 'desc' },
      take: 30,
    });
    return rooms.map((r) => this.formatRoom(r));
  }

  async getActiveRoomForUser(userId: string) {
    const room = await this.prisma.raceRoom.findFirst({
      where: {
        status: {
          in: [RaceRoomStatus.COUNTDOWN, RaceRoomStatus.IN_PROGRESS],
        },
        participants: {
          some: { userId, leftAt: null },
        },
      },
      include: ROOM_INCLUDE,
      orderBy: { updatedAt: 'desc' },
    });
    return room ? this.formatRoom(room) : null;
  }

  async ensureRoomConversation(viewerId: string, roomId: string) {
    const room = await this.prisma.raceRoom.findUnique({
      where: { id: roomId },
      include: {
        participants: { select: { userId: true, role: true, leftAt: true } },
      },
    });
    if (!room) {
      throw new NotFoundException('Race room not found.');
    }

    const isMember = room.participants.some((p) => p.userId === viewerId);
    if (!isMember) {
      throw new ForbiddenException('Only race room participants can access the portal chat.');
    }

    if (room.conversationId) {
      // Ensure caller is registered as a member in case of pre-existing state
      await this.prisma.conversationMember?.upsert?.({
        where: {
          conversationId_userId: {
            conversationId: room.conversationId,
            userId: viewerId,
          },
        },
        create: {
          conversationId: room.conversationId,
          userId: viewerId,
          role: room.creatorId === viewerId ? ConversationRole.OWNER : ConversationRole.MEMBER,
        },
        update: {},
      });
      return {
        room_id: room.id,
        conversation_id: room.conversationId,
        title: room.roomName,
      };
    }

    const conversationId = await this.prisma.$transaction(async (tx) => {
      if (typeof (tx as any).$queryRaw === 'function') {
        await tx.$queryRaw`SELECT "id" FROM "race_rooms" WHERE "id" = ${roomId}::uuid FOR UPDATE`;
      }
      const locked = await tx.raceRoom.findUnique({
        where: { id: roomId },
        include: { participants: { where: { leftAt: null } } },
      });
      if (!locked) {
        throw new NotFoundException('Race room not found.');
      }
      if (locked.conversationId) {
        return locked.conversationId;
      }

      const memberUserIds = Array.from(
        new Set([locked.creatorId, viewerId, ...locked.participants.map((p) => p.userId)]),
      );
      const conv = await tx.conversation.create({
        data: {
          type: ConversationType.GROUP,
          title: locked.roomName,
          description: 'Portal race group chat',
          creatorId: locked.creatorId,
          members: {
            createMany: {
              data: memberUserIds.map((uid) => ({
                userId: uid,
                role: uid === locked.creatorId ? ConversationRole.OWNER : ConversationRole.MEMBER,
              })),
              skipDuplicates: true,
            },
          },
        },
      });
      await tx.raceRoom.update({
        where: { id: roomId },
        data: { conversationId: conv.id },
      });
      return conv.id;
    });

    return {
      room_id: room.id,
      conversation_id: conversationId,
      title: room.roomName,
    };
  }

  async getRoom(viewerId: string, roomId: string) {
    const room = await this.prisma.raceRoom.findUnique({
      where: { id: roomId },
      include: ROOM_INCLUDE,
    });
    if (!room) {
      throw new NotFoundException('Race room not found.');
    }

    const isMember = room.participants.some((p) => p.userId === viewerId);
    if (!isMember) {
      await this.assertRoomVisibilityAccess(viewerId, room.id, room.creatorId, room.visibility);
    }

    return this.formatRoom(room);
  }

  async createRoom(creatorId: string, dto: CreateRaceRoomDto) {
    const capacity = dto.capacity;
    if (capacity < 2 || capacity > 4) {
      throw new BadRequestException('Multiplayer room capacity must be 2, 3, or 4.');
    }

    const raceType = dto.race_type ?? RaceType.sprint;
    const durationMinutes =
      raceType === RaceType.endurance ? 1440 : Math.min(Math.max(dto.duration_minutes ?? 15, 5), 60);
    const visibility = dto.visibility ?? RaceRoomVisibility.PUBLIC;
    const inviteOnly = dto.invite_only ?? visibility === RaceRoomVisibility.PRIVATE;

    let inviteCode = generateShortCode('RM', 6);
    for (let i = 0; i < 6; i++) {
      const exists = await this.prisma.raceRoom.findUnique({
        where: { inviteCode },
        select: { id: true },
      });
      if (!exists) break;
      inviteCode = generateShortCode('RM', 6);
    }

    const roomName = dto.room_name.trim();
    const created = await this.prisma.$transaction(async (tx) => {
      let conversationId: string | null = null;
      if (tx?.conversation?.create) {
        const conv = await tx.conversation.create({
          data: {
            type: ConversationType.GROUP,
            title: roomName,
            description: 'Portal race group chat',
            creatorId,
            members: {
              create: {
                userId: creatorId,
                role: ConversationRole.OWNER,
              },
            },
          },
        });
        conversationId = conv.id;
      }

      return tx.raceRoom.create({
        data: {
          creatorId,
          roomName,
          raceType,
          durationMinutes,
          capacity,
          visibility,
          inviteOnly,
          status: RaceRoomStatus.WAITING_FOR_PLAYERS,
          inviteCode,
          conversationId,
          countdownSeconds: COUNTDOWN_SECONDS,
          expiresAt: new Date(Date.now() + ROOM_WAIT_TTL_MS),
          participants: {
            create: {
              userId: creatorId,
              role: RaceParticipantRole.CREATOR,
              isReady: false,
              isConnected: true,
            },
          },
        },
        include: ROOM_INCLUDE,
      });
    });

    const formatted = this.formatRoom(created);
    if (visibility === RaceRoomVisibility.PUBLIC && !inviteOnly) {
      this.realtime?.emitToPortal('race:room:created', formatted);
    }
    return formatted;
  }

  /**
   * Atomic transactional join using a PostgreSQL row lock (`FOR UPDATE`) so
   * concurrent join attempts can never exceed the room's 2-4 player capacity.
   */
  async joinRoom(
    userId: string,
    roomId: string,
    opts: { fromInviteId?: string; viaCode?: boolean } = {},
  ) {
    const joined = await this.prisma.$transaction(async (tx) => {
      // Lock the room row for update to serialize concurrent joins
      if (typeof (tx as any).$queryRaw === 'function') {
        await tx.$queryRaw`SELECT "id" FROM "race_rooms" WHERE "id" = ${roomId}::uuid FOR UPDATE`;
      }

      const room = await tx.raceRoom.findUnique({
        where: { id: roomId },
        include: {
          participants: { where: { leftAt: null } },
        },
      });

      if (!room) {
        throw new NotFoundException('Race room not found.');
      }

      const joinableStatuses: RaceRoomStatus[] = [
        RaceRoomStatus.WAITING_FOR_PLAYERS,
        RaceRoomStatus.FULL,
      ];

      // Already an active participant → idempotent return
      const alreadyActive = room.participants.find((p) => p.userId === userId);
      if (alreadyActive) {
        return tx.raceRoom.findUnique({ where: { id: roomId }, include: ROOM_INCLUDE });
      }

      if (!joinableStatuses.includes(room.status)) {
        throw new ConflictException(`Cannot join a race room with status ${room.status}.`);
      }

      if (room.expiresAt.getTime() <= Date.now()) {
        await tx.raceRoom.update({
          where: { id: roomId },
          data: { status: RaceRoomStatus.EXPIRED },
        });
        throw new ConflictException('This race room has expired.');
      }

      if (room.participants.length >= room.capacity) {
        throw new ConflictException('This race room is already full.');
      }

      // Check block relationship with room creator
      const block = await tx.userBlock.findFirst({
        where: {
          OR: [
            { blockerId: userId, blockedId: room.creatorId },
            { blockerId: room.creatorId, blockedId: userId },
          ],
        },
        select: { id: true },
      });
      if (block) {
        throw new ForbiddenException('You cannot join this race room.');
      }

      // Enforce visibility/invite-only rules
      if (!opts.fromInviteId && !opts.viaCode) {
        if (room.inviteOnly || room.visibility === RaceRoomVisibility.PRIVATE) {
          const invite = await tx.raceInvitation.findFirst({
            where: {
              roomId,
              inviteeId: userId,
              status: RaceInvitationStatus.PENDING,
              expiresAt: { gt: new Date() },
            },
            select: { id: true },
          });
          if (!invite) {
            throw new ForbiddenException('An invitation or invite code is required to join this room.');
          }
        } else if (room.visibility === RaceRoomVisibility.FRIENDS_ONLY) {
          const friendship = await tx.friendship.findFirst({
            where: {
              status: FriendshipStatus.ACCEPTED,
              OR: [
                { requesterId: userId, addresseeId: room.creatorId },
                { requesterId: room.creatorId, addresseeId: userId },
              ],
            },
            select: { id: true },
          });
          if (!friendship) {
            throw new ForbiddenException('This race room is for friends only.');
          }
        }
      }

      // Upsert participant (handles re-joining after having previously left)
      await tx.raceRoomParticipant.upsert({
        where: { roomId_userId: { roomId, userId } },
        create: {
          roomId,
          userId,
          role: RaceParticipantRole.PARTICIPANT,
          isReady: false,
          isConnected: true,
        },
        update: {
          leftAt: null,
          isReady: false,
          isConnected: true,
          disconnectedAt: null,
          reconnectDeadlineAt: null,
          joinedAt: new Date(),
        },
      });

      if (opts.fromInviteId) {
        await tx.raceInvitation.update({
          where: { id: opts.fromInviteId },
          data: { status: RaceInvitationStatus.ACCEPTED, respondedAt: new Date() },
        });
      } else {
        await tx.raceInvitation.updateMany({
          where: {
            roomId,
            inviteeId: userId,
            status: RaceInvitationStatus.PENDING,
          },
          data: { status: RaceInvitationStatus.ACCEPTED, respondedAt: new Date() },
        });
      }

      // Keep persistent portal group chat membership synchronized
      let conversationId = room.conversationId ?? null;
      if (!conversationId && tx?.conversation?.create) {
        const existingMemberIds = Array.from(
          new Set([room.creatorId, userId, ...room.participants.map((p) => p.userId)]),
        );
        const conv = await tx.conversation.create({
          data: {
            type: ConversationType.GROUP,
            title: room.roomName,
            description: 'Portal race group chat',
            creatorId: room.creatorId,
            members: {
              createMany: {
                data: existingMemberIds.map((uid) => ({
                  userId: uid,
                  role: uid === room.creatorId ? ConversationRole.OWNER : ConversationRole.MEMBER,
                })),
                skipDuplicates: true,
              },
            },
          },
        });
        conversationId = conv.id;
      } else if (conversationId && tx?.conversationMember?.upsert) {
        await tx.conversationMember.upsert({
          where: {
            conversationId_userId: {
              conversationId,
              userId,
            },
          },
          create: {
            conversationId,
            userId,
            role: ConversationRole.MEMBER,
          },
          update: {},
        });
      }

      const newCount = room.participants.length + 1;
      const nextStatus =
        newCount >= room.capacity ? RaceRoomStatus.FULL : RaceRoomStatus.WAITING_FOR_PLAYERS;

      await tx.raceRoom.update({
        where: { id: roomId },
        data: {
          status: nextStatus,
          ...(conversationId && !room.conversationId ? { conversationId } : {}),
        },
      });

      return tx.raceRoom.findUnique({ where: { id: roomId }, include: ROOM_INCLUDE });
    });

    const formatted = this.formatRoom(joined!);
    this.emitToRoomAndParticipants(formatted, 'race:room:joined', {
      room_id: roomId,
      user_id: userId,
      room: formatted,
    });
    this.emitToRoomAndParticipants(formatted, 'race:room:updated', formatted);
    this.emitToPortalIfPublic(formatted, 'race:room:updated', formatted);
    if (formatted.status === RaceRoomStatus.FULL) {
      this.emitToRoomAndParticipants(formatted, 'race:room:full', formatted);
    }
    return formatted;
  }

  async joinByCode(userId: string, inviteCode: string) {
    const code = inviteCode.trim().toUpperCase();
    const room = await this.prisma.raceRoom.findUnique({
      where: { inviteCode: code },
      select: { id: true },
    });
    if (!room) {
      throw new NotFoundException('No race room found with that invite code.');
    }
    return this.joinRoom(userId, room.id, { viaCode: true });
  }

  async leaveRoom(userId: string, roomId: string) {
    const result = await this.prisma.$transaction(async (tx) => {
      if (typeof (tx as any).$queryRaw === 'function') {
        await tx.$queryRaw`SELECT "id" FROM "race_rooms" WHERE "id" = ${roomId}::uuid FOR UPDATE`;
      }

      const room = await tx.raceRoom.findUnique({
        where: { id: roomId },
        include: { participants: { where: { leftAt: null }, orderBy: { joinedAt: 'asc' } } },
      });
      if (!room) {
        throw new NotFoundException('Race room not found.');
      }

      const me = room.participants.find((p) => p.userId === userId);
      if (!me) {
        throw new BadRequestException('You are not currently in this race room.');
      }

      if (
        room.status === RaceRoomStatus.IN_PROGRESS ||
        room.status === RaceRoomStatus.COMPLETED
      ) {
        throw new ConflictException('Cannot leave a race room that has already started.');
      }

      const now = new Date();
      await tx.raceRoomParticipant.update({
        where: { id: me.id },
        data: { leftAt: now, isReady: false },
      });

      const remaining = room.participants.filter((p) => p.userId !== userId);
      if (room.conversationId && tx?.conversationMember?.deleteMany) {
        await tx.conversationMember.deleteMany({
          where: { conversationId: room.conversationId, userId },
        });
      }
      if (remaining.length === 0) {
        await tx.raceRoom.update({
          where: { id: roomId },
          data: {
            status: RaceRoomStatus.CANCELLED,
            cancelledAt: now,
            cancelReason: 'All participants left the room.',
          },
        });
        await tx.raceInvitation.updateMany({
          where: { roomId, status: RaceInvitationStatus.PENDING },
          data: { status: RaceInvitationStatus.CANCELLED },
        });
      } else {
        let newCreatorId = room.creatorId;
        if (room.creatorId === userId) {
          newCreatorId = remaining[0].userId;
          await tx.raceRoomParticipant.update({
            where: { id: remaining[0].id },
            data: { role: RaceParticipantRole.CREATOR },
          });
          if (room.conversationId && tx?.conversationMember?.updateMany) {
            await tx.conversationMember.updateMany({
              where: { conversationId: room.conversationId, userId: newCreatorId },
              data: { role: ConversationRole.OWNER },
            });
          }
        }
        const remainingAllReady =
          remaining.length >= 2 && remaining.every((p) => p.isReady);
        await tx.raceRoom.update({
          where: { id: roomId },
          data: {
            creatorId: newCreatorId,
            status: remainingAllReady ? RaceRoomStatus.READY : RaceRoomStatus.WAITING_FOR_PLAYERS,
            countdownStartedAt: null,
          },
        });
      }

      return tx.raceRoom.findUnique({ where: { id: roomId }, include: ROOM_INCLUDE });
    });

    const formatted = this.formatRoom(result!);
    this.emitToRoomAndParticipants(formatted, 'race:room:left', {
      room_id: roomId,
      user_id: userId,
      room: formatted,
    });
    this.realtime?.emitToUser(userId, 'race:room:left', {
      room_id: roomId,
      user_id: userId,
      room: formatted,
    });
    if (formatted.status === RaceRoomStatus.CANCELLED) {
      this.emitToRoomAndParticipants(formatted, 'race:cancelled', formatted);
      this.emitToPortalIfPublic(formatted, 'race:cancelled', formatted);
    } else {
      this.emitToRoomAndParticipants(formatted, 'race:room:updated', formatted);
      this.emitToPortalIfPublic(formatted, 'race:room:updated', formatted);
    }
    return formatted;
  }

  async setReady(userId: string, roomId: string, isReady: boolean) {
    const updated = await this.prisma.$transaction(async (tx) => {
      if (typeof (tx as any).$queryRaw === 'function') {
        await tx.$queryRaw`SELECT "id" FROM "race_rooms" WHERE "id" = ${roomId}::uuid FOR UPDATE`;
      }

      const room = await tx.raceRoom.findUnique({
        where: { id: roomId },
        include: { participants: { where: { leftAt: null } } },
      });
      if (!room) {
        throw new NotFoundException('Race room not found.');
      }

      const allowed: RaceRoomStatus[] = [
        RaceRoomStatus.WAITING_FOR_PLAYERS,
        RaceRoomStatus.FULL,
        RaceRoomStatus.READY,
      ];
      if (!allowed.includes(room.status)) {
        throw new ConflictException(`Cannot change ready state while room is ${room.status}.`);
      }

      const me = room.participants.find((p) => p.userId === userId);
      if (!me) {
        throw new ForbiddenException('You are not a participant in this race room.');
      }

      await tx.raceRoomParticipant.update({
        where: { id: me.id },
        data: { isReady },
      });

      const refreshed = await tx.raceRoomParticipant.findMany({
        where: { roomId, leftAt: null },
      });
      const allReady = refreshed.length >= 2 && refreshed.every((p) => p.isReady);
      const isFull = refreshed.length >= room.capacity;

      let nextStatus = room.status;
      let countdownStartedAt: Date | null = null;

      if (allReady) {
        // Explicit host Start button transitions READY -> COUNTDOWN so the host controls the exact start
        nextStatus = RaceRoomStatus.READY;
      } else if (isFull) {
        nextStatus = RaceRoomStatus.FULL;
      } else {
        nextStatus = RaceRoomStatus.WAITING_FOR_PLAYERS;
      }

      await tx.raceRoom.update({
        where: { id: roomId },
        data: { status: nextStatus, countdownStartedAt },
      });

      return tx.raceRoom.findUnique({ where: { id: roomId }, include: ROOM_INCLUDE });
    });

    const formatted = this.formatRoom(updated!);
    this.emitToRoomAndParticipants(formatted, 'race:room:ready', {
      room_id: roomId,
      user_id: userId,
      is_ready: isReady,
      room: formatted,
    });
    this.emitToRoomAndParticipants(formatted, 'race:room:updated', formatted);
    this.emitToPortalIfPublic(formatted, 'race:room:updated', formatted);

    return formatted;
  }

  async startCountdownEarly(userId: string, roomId: string) {
    const updated = await this.prisma.$transaction(async (tx) => {
      if (typeof (tx as any).$queryRaw === 'function') {
        await tx.$queryRaw`SELECT "id" FROM "race_rooms" WHERE "id" = ${roomId}::uuid FOR UPDATE`;
      }
      const room = await tx.raceRoom.findUnique({
        where: { id: roomId },
        include: { participants: { where: { leftAt: null } } },
      });
      if (!room) throw new NotFoundException('Race room not found.');
      if (room.creatorId !== userId) {
        throw new ForbiddenException('Only the room host can start the race.');
      }
      if (room.participants.length < 2) {
        throw new BadRequestException('At least 2 players are required to start.');
      }
      const unready = room.participants.filter((p) => !p.isReady);
      if (unready.length > 0) {
        throw new ConflictException('All joined participants must be ready before starting the race.');
      }
      const allowed: RaceRoomStatus[] = [
        RaceRoomStatus.WAITING_FOR_PLAYERS,
        RaceRoomStatus.FULL,
        RaceRoomStatus.READY,
      ];
      if (!allowed.includes(room.status)) {
        throw new ConflictException(`Room cannot start from status ${room.status}.`);
      }

      const countdownStartedAt = new Date();
      const startedAt = new Date(countdownStartedAt.getTime() + COUNTDOWN_SECONDS * 1000);
      const endedAt = new Date(startedAt.getTime() + room.durationMinutes * 60 * 1000);
      await tx.raceRoom.update({
        where: { id: roomId },
        data: {
          status: RaceRoomStatus.COUNTDOWN,
          countdownSeconds: COUNTDOWN_SECONDS,
          countdownStartedAt,
          startedAt,
          endedAt,
        },
      });
      return tx.raceRoom.findUnique({ where: { id: roomId }, include: ROOM_INCLUDE });
    });

    const formatted = this.formatRoom(updated!);
    const countdownPayload = {
      room_id: roomId,
      countdown_seconds: formatted.countdown_seconds,
      countdown_started_at: formatted.countdown_started_at,
      started_at: formatted.started_at,
      ended_at: formatted.ended_at,
      server_time: formatted.server_time,
      room: formatted,
    };
    this.emitToRoomAndParticipants(formatted, 'race:countdown', countdownPayload);
    this.emitToRoomAndParticipants(formatted, 'race:room:updated', formatted);
    this.emitToPortalIfPublic(formatted, 'race:room:updated', formatted);
    return formatted;
  }

  async cancelRoom(userId: string, roomId: string) {
    const updated = await this.prisma.$transaction(async (tx) => {
      if (typeof (tx as any).$queryRaw === 'function') {
        await tx.$queryRaw`SELECT "id" FROM "race_rooms" WHERE "id" = ${roomId}::uuid FOR UPDATE`;
      }
      const room = await tx.raceRoom.findUnique({ where: { id: roomId } });
      if (!room) throw new NotFoundException('Race room not found.');
      if (room.creatorId !== userId) {
        throw new ForbiddenException('Only the room creator can cancel this room.');
      }
      if (
        room.status === RaceRoomStatus.IN_PROGRESS ||
        room.status === RaceRoomStatus.COMPLETED
      ) {
        throw new ConflictException('Cannot cancel a race that has already started or finished.');
      }
      if (
        room.status === RaceRoomStatus.CANCELLED ||
        room.status === RaceRoomStatus.EXPIRED
      ) {
        return tx.raceRoom.findUnique({ where: { id: roomId }, include: ROOM_INCLUDE });
      }
      await tx.raceInvitation.updateMany({
        where: { roomId, status: RaceInvitationStatus.PENDING },
        data: { status: RaceInvitationStatus.CANCELLED },
      });
      return tx.raceRoom.update({
        where: { id: roomId },
        data: {
          status: RaceRoomStatus.CANCELLED,
          countdownStartedAt: null,
          startedAt: null,
          endedAt: null,
          cancelledAt: new Date(),
          cancelReason: 'Cancelled by room creator.',
        },
        include: ROOM_INCLUDE,
      });
    });

    const formatted = this.formatRoom(updated!);
    this.emitToRoomAndParticipants(formatted, 'race:cancelled', formatted);
    this.emitToPortalIfPublic(formatted, 'race:cancelled', formatted);
    return formatted;
  }

  async sendInvitations(
    inviterId: string,
    roomId: string,
    dto: CreateRoomInvitationsDto,
  ) {
    const room = await this.prisma.raceRoom.findUnique({
      where: { id: roomId },
      include: {
        creator: { select: { id: true, displayName: true } },
        participants: { where: { leftAt: null } },
      },
    });
    if (!room) throw new NotFoundException('Race room not found.');

    const isMember = room.participants.some((p) => p.userId === inviterId);
    if (!isMember) {
      throw new ForbiddenException('Only room participants can invite players.');
    }
    if (
      room.status !== RaceRoomStatus.WAITING_FOR_PLAYERS &&
      room.status !== RaceRoomStatus.FULL
    ) {
      throw new ConflictException('Invitations can only be sent before the race starts.');
    }

    const inviter = await this.prisma.user.findUnique({
      where: { id: inviterId },
      select: { displayName: true },
    });

    const uniqueIds = Array.from(new Set(dto.invitee_ids.filter((id) => id !== inviterId)));
    const createdInvites = [];
    const expiresAt = new Date(Date.now() + INVITE_TTL_MS);

    for (const inviteeId of uniqueIds) {
      const target = await this.prisma.user.findUnique({
        where: { id: inviteeId },
        select: { id: true, isGuest: true },
      });
      if (!target || target.isGuest) continue;

      const blocked = await this.prisma.userBlock.findFirst({
        where: {
          OR: [
            { blockerId: inviterId, blockedId: inviteeId },
            { blockerId: inviteeId, blockedId: inviterId },
          ],
        },
        select: { id: true },
      });
      if (blocked) continue;

      const existingMember = room.participants.some((p) => p.userId === inviteeId);
      if (existingMember) continue;

      const existingInvite = await this.prisma.raceInvitation.findFirst({
        where: {
          roomId,
          inviteeId,
          status: RaceInvitationStatus.PENDING,
          expiresAt: { gt: new Date() },
        },
      });
      if (existingInvite) {
        createdInvites.push(existingInvite);
        continue;
      }

      const invite = await this.prisma.raceInvitation.create({
        data: {
          roomId,
          inviterId,
          inviteeId,
          message: dto.message?.trim() || null,
          expiresAt,
        },
      });
      createdInvites.push(invite);

      const payload = {
        id: invite.id,
        room_id: roomId,
        room_name: room.roomName,
        race_type: room.raceType,
        capacity: room.capacity,
        duration_minutes: room.durationMinutes,
        inviter_id: inviterId,
        inviter_name: inviter?.displayName ?? 'Runner',
        message: invite.message,
        expires_at: invite.expiresAt.toISOString(),
        created_at: invite.createdAt.toISOString(),
      };

      this.realtime?.emitToUser(inviteeId, 'race:invitation:new', payload);
      await this.notifications.notifyUsers({
        userIds: [inviteeId],
        type: NotificationType.RACE_INVITE,
        title: 'Race invitation',
        body: `${inviter?.displayName ?? 'A runner'} invited you to "${room.roomName}".`,
        channelId: 'walking_together_races',
        data: { roomId, invitationId: invite.id, screen: 'race_portal' },
      });
    }

    return {
      sent_count: createdInvites.length,
      invitations: createdInvites.map((i) => ({
        id: i.id,
        room_id: i.roomId,
        invitee_id: i.inviteeId,
        status: i.status,
        expires_at: i.expiresAt.toISOString(),
      })),
    };
  }

  async listPendingInvitations(userId: string) {
    const rows = await this.prisma.raceInvitation.findMany({
      where: {
        inviteeId: userId,
        status: RaceInvitationStatus.PENDING,
        expiresAt: { gt: new Date() },
        room: {
          status: {
            in: [RaceRoomStatus.WAITING_FOR_PLAYERS, RaceRoomStatus.FULL],
          },
        },
      },
      include: {
        inviter: {
          select: {
            id: true,
            displayName: true,
            username: true,
            level: true,
          },
        },
        room: {
          include: {
            participants: { where: { leftAt: null }, select: { id: true } },
          },
        },
      },
      orderBy: { createdAt: 'desc' },
    });

    return rows.map((r) => ({
      id: r.id,
      room_id: r.roomId,
      room_name: r.room.roomName,
      race_type: r.room.raceType,
      duration_minutes: r.room.durationMinutes,
      capacity: r.room.capacity,
      participant_count: r.room.participants.length,
      status: r.status,
      message: r.message,
      inviter: {
        id: r.inviter.id,
        display_name: r.inviter.displayName,
        username: r.inviter.username,
        level: r.inviter.level,
      },
      expires_at: r.expiresAt.toISOString(),
      created_at: r.createdAt.toISOString(),
    }));
  }

  async respondToInvitation(userId: string, invitationId: string, accept: boolean) {
    const invite = await this.prisma.raceInvitation.findUnique({
      where: { id: invitationId },
    });
    if (!invite) {
      throw new NotFoundException('Race invitation not found.');
    }
    if (invite.inviteeId !== userId) {
      throw new ForbiddenException('Only the invited player can respond.');
    }
    if (invite.status !== RaceInvitationStatus.PENDING) {
      throw new ConflictException(`Invitation is already ${invite.status}.`);
    }
    if (invite.expiresAt.getTime() <= Date.now()) {
      await this.prisma.raceInvitation.update({
        where: { id: invitationId },
        data: { status: RaceInvitationStatus.EXPIRED },
      });
      throw new ConflictException('This race invitation has expired.');
    }

    if (!accept) {
      await this.prisma.raceInvitation.update({
        where: { id: invitationId },
        data: { status: RaceInvitationStatus.DECLINED, respondedAt: new Date() },
      });
      return { declined: true, invitation_id: invitationId };
    }

    const room = await this.joinRoom(userId, invite.roomId, {
      fromInviteId: invitationId,
    });
    return { accepted: true, invitation_id: invitationId, room };
  }

  /**
   * Ingests validated multiplayer telemetry samples, rejects duplicates/out-of-order
   * replays, runs multi-signal anti-cheat evaluation, stores evidence if flagged, and
   * broadcasts live participant standings.
   */
  async submitSamples(userId: string, roomId: string, samples: RaceRoomSampleDto[]) {
    const sortedSamples = [...samples].sort((a, b) => a.sequence - b.sequence);
    const expiresAt = new Date(Date.now() + RAW_RETENTION_DAYS * 24 * 60 * 60 * 1000);

    const txOutcome = await this.prisma.$transaction(async (tx) => {
      // Lock room FOR SHARE so concurrent participants can upload in parallel while
      // blocking finalizeRoom's FOR UPDATE until in-flight telemetry commits (and vice versa).
      if (typeof (tx as any).$queryRaw === 'function') {
        await tx.$queryRaw`SELECT "id" FROM "race_rooms" WHERE "id" = ${roomId}::uuid FOR SHARE`;
      }

      const room = await tx.raceRoom.findUnique({
        where: { id: roomId },
        include: { participants: { where: { leftAt: null } } },
      });
      if (!room) throw new NotFoundException('Race room not found.');
      if (room.status !== RaceRoomStatus.IN_PROGRESS) {
        throw new ConflictException(
          'Telemetry samples are only accepted while the race is in progress.',
        );
      }

      const baseParticipant = room.participants.find((p) => p.userId === userId);
      if (!baseParticipant) {
        throw new ForbiddenException('You are not a participant in this race room.');
      }

      // Serialize concurrent telemetry uploads for the SAME participant.
      if (typeof (tx as any).$queryRaw === 'function') {
        await tx.$queryRaw`SELECT "id" FROM "race_room_participants" WHERE "id" = ${baseParticipant.id}::uuid FOR UPDATE`;
      }

      const participant =
        (typeof (tx as any).raceRoomParticipant?.findUnique === 'function'
          ? await tx.raceRoomParticipant.findUnique({ where: { id: baseParticipant.id } })
          : null) ?? baseParticipant;

      if (participant.disqualified) {
        return {
          earlyDisqualified: true as const,
          response: {
            accepted_count: 0,
            rejected_count: samples.length,
            already_processed_count: 0,
            last_sequence: participant.lastSequence ?? -1,
            server_time: new Date().toISOString(),
            started_at: room.startedAt?.toISOString() ?? null,
            ended_at: room.endedAt?.toISOString() ?? null,
            validated_distance_meters: participant.validatedDistanceMeters,
            steps: participant.steps,
            calories: participant.calories,
            tracking_quality: participant.trackingQuality,
            disqualified: true,
            risk_level: AntiCheatRiskLevel.DISQUALIFIED,
            disqualification_reason:
              participant.disqualificationReason ?? 'Fair-play verification failed.',
          },
        };
      }

      let lastSequence = participant.lastSequence ?? -1;
      let acceptedCount = 0;
      let rejectedCount = 0;
      let alreadyProcessedCount = 0;
      const rejectedReasons: Record<string, number> = {};
      const recordReject = (reason: string) => {
        rejectedCount++;
        rejectedReasons[reason] = (rejectedReasons[reason] ?? 0) + 1;
      };

      const minAllowedMs = room.startedAt ? room.startedAt.getTime() - START_WINDOW_GRACE_MS : null;
      const maxAllowedMs = room.endedAt ? room.endedAt.getTime() + END_WINDOW_GRACE_MS : null;
      const timeWindowFilter: Prisma.RaceProgressPointWhereInput =
        minAllowedMs !== null || maxAllowedMs !== null
          ? {
              recordedAt: {
                ...(minAllowedMs !== null ? { gte: new Date(minAllowedMs) } : {}),
                ...(maxAllowedMs !== null ? { lte: new Date(maxAllowedMs) } : {}),
              },
            }
          : {};

      const lastStored = await tx.raceProgressPoint.findFirst({
        where: { roomId, userId, ...timeWindowFilter },
        orderBy: [{ recordedAt: 'desc' }, { sequence: 'desc' }],
      });
      let prevPoint: RawTelemetryPoint | null = lastStored
        ? {
            recordedAt: lastStored.recordedAt,
            latitude: lastStored.latitude,
            longitude: lastStored.longitude,
            accuracy: lastStored.accuracy,
            distanceMeters: lastStored.distanceMeters,
            steps: lastStored.steps,
            calories: lastStored.calories,
            speedKmh: lastStored.speedKmh,
            accelerationMagnitude: lastStored.accelerationMagnitude,
            accelerometerFreqHz: lastStored.accelerometerFreqHz,
            gyroMagnitude: lastStored.gyroMagnitude,
            activityType: lastStored.activityType,
            sequence: lastStored.sequence,
            sampleHash: lastStored.sampleHash,
            hasStepSensor: lastStored.hasStepSensor,
            hasGyroSensor: lastStored.hasGyroSensor,
            mockLocation: lastStored.mockLocation,
            provider: lastStored.provider,
          }
        : null;

      for (const s of sortedSamples) {
        const recordedAt = new Date(s.recorded_at);
        if (Number.isNaN(recordedAt.getTime())) {
          recordReject('invalid_timestamp');
          continue;
        }
        if (s.sequence <= lastSequence) {
          alreadyProcessedCount++;
          recordReject('duplicate_sequence');
          continue;
        }
        if (minAllowedMs !== null && recordedAt.getTime() < minAllowedMs) {
          recordReject('before_race_start');
          continue;
        }
        if (maxAllowedMs !== null && recordedAt.getTime() > maxAllowedMs) {
          recordReject('after_race_end');
          continue;
        }

        const clientSampleId = s.client_sample_id?.trim() || null;
        const sampleHash = crypto
          .createHash('sha256')
          .update(
            clientSampleId
              ? `${roomId}:${userId}:cid:${clientSampleId}`
              : `${roomId}:${userId}:seq:${s.sequence}`,
          )
          .digest('hex');

        const candidate: RawTelemetryPoint = {
          recordedAt,
          latitude: s.latitude,
          longitude: s.longitude,
          accuracy: s.accuracy,
          distanceMeters: s.distance_meters,
          steps: s.steps,
          calories: s.calories,
          speedKmh: s.speed_kmh,
          accelerationMagnitude: s.acceleration_magnitude,
          accelerometerFreqHz: s.accelerometer_freq_hz ?? null,
          gyroMagnitude: s.gyro_magnitude ?? null,
          activityType: s.activity_type ?? null,
          sequence: s.sequence,
          sampleHash,
          hasStepSensor: s.has_step_sensor ?? null,
          hasGyroSensor: s.has_gyro_sensor ?? null,
          mockLocation: Boolean(s.mock_location),
          provider: s.provider ?? 'gps',
        };

        const quickCheck = this.antiCheat.validateProgressPoint(prevPoint, candidate);
        if (!quickCheck.valid) {
          recordReject(
            quickCheck.reason?.includes('later') ? 'out_of_order_timestamp' : 'invalid_sample',
          );
          continue;
        }

        // Pre-check duplicates inside the locked transaction so PostgreSQL never aborts
        // the enclosing transaction on a unique constraint violation (23505/P2002).
        const existingDup = await tx.raceProgressPoint.findFirst({
          where: {
            roomId,
            userId,
            OR: [
              ...(clientSampleId ? [{ clientSampleId }] : []),
              { sampleHash },
            ],
          },
          select: { id: true },
        });
        if (existingDup) {
          alreadyProcessedCount++;
          recordReject('duplicate_idempotent');
          continue;
        }

        try {
          await tx.raceProgressPoint.create({
            data: {
              roomId,
              userId,
              recordedAt,
              latitude: s.latitude,
              longitude: s.longitude,
              accuracy: s.accuracy,
              distanceMeters: s.distance_meters,
              steps: s.steps,
              calories: s.calories,
              speedKmh: s.speed_kmh,
              accelerationMagnitude: s.acceleration_magnitude,
              accelerometerFreqHz: s.accelerometer_freq_hz ?? null,
              gyroMagnitude: s.gyro_magnitude ?? null,
              activityType: s.activity_type ?? null,
              sequence: s.sequence,
              clientSampleId,
              sampleHash,
              validationStatus: 'ACCEPTED',
              hasStepSensor: s.has_step_sensor ?? null,
              hasGyroSensor: s.has_gyro_sensor ?? null,
              mockLocation: Boolean(s.mock_location),
              provider: s.provider ?? 'gps',
              clientSuspicionScore: s.client_suspicion_score ?? null,
              isFinal: Boolean(s.is_final),
              expiresAt,
            },
          });
          acceptedCount++;
          lastSequence = Math.max(lastSequence, s.sequence);
          prevPoint = candidate;
        } catch (err) {
          if (
            err instanceof Prisma.PrismaClientKnownRequestError &&
            err.code === 'P2002'
          ) {
            alreadyProcessedCount++;
            recordReject('duplicate_idempotent');
            continue;
          }
          throw err;
        }
      }

      // Re-evaluate participant strictly from persisted in-window telemetry rows.
      const allPoints = await tx.raceProgressPoint.findMany({
        where: { roomId, userId, ...timeWindowFilter },
        orderBy: [{ recordedAt: 'asc' }, { sequence: 'asc' }],
      });
      const evalResult = this.antiCheat.evaluateMultiplayerTelemetry(
        allPoints.map((p) => ({
          recordedAt: p.recordedAt,
          latitude: p.latitude,
          longitude: p.longitude,
          accuracy: p.accuracy,
          distanceMeters: p.distanceMeters,
          steps: p.steps,
          calories: p.calories,
          speedKmh: p.speedKmh,
          accelerationMagnitude: p.accelerationMagnitude,
          accelerometerFreqHz: p.accelerometerFreqHz,
          gyroMagnitude: p.gyroMagnitude,
          activityType: p.activityType,
          sequence: p.sequence,
          sampleHash: p.sampleHash,
          hasStepSensor: p.hasStepSensor,
          hasGyroSensor: p.hasGyroSensor,
          mockLocation: p.mockLocation,
          provider: p.provider,
        })),
        {
          raceType: room.raceType,
          durationMinutes: room.durationMinutes,
          startTime: room.startedAt,
        },
      );

      const effectiveNowMs = room.endedAt
        ? Math.min(Date.now(), room.endedAt.getTime())
        : Date.now();
      const elapsedSec = room.startedAt
        ? Math.max(1, (effectiveNowMs - room.startedAt.getTime()) / 1000)
        : 1;
      const avgSpeedKmh = Number(
        ((evalResult.verifiedDistanceMeters / elapsedSec) * 3.6).toFixed(2),
      );
      const nextLastSequence = Math.max(participant.lastSequence ?? -1, lastSequence);
      const nextDistance = evalResult.disqualified
        ? participant.validatedDistanceMeters
        : evalResult.verifiedDistanceMeters;
      const nextSteps = evalResult.disqualified ? participant.steps : evalResult.verifiedSteps;
      const nextCalories = evalResult.disqualified
        ? participant.calories
        : evalResult.verifiedCalories;

      await tx.raceRoomParticipant.update({
        where: { id: participant.id },
        data: {
          lastSequence: nextLastSequence,
          lastSampleAt: prevPoint?.recordedAt ?? participant.lastSampleAt,
          validatedDistanceMeters: nextDistance,
          steps: nextSteps,
          calories: nextCalories,
          avgSpeedKmh,
          trackingQuality: evalResult.trackingQuality,
          suspicionScore: evalResult.suspicionScore,
          antiCheatRiskLevel: evalResult.riskLevel,
          disqualified: evalResult.disqualified,
          disqualificationReason: evalResult.disqualificationReason,
          isConnected: true,
          disconnectedAt: null,
          reconnectDeadlineAt: null,
        },
      });

      if (evalResult.riskLevel !== AntiCheatRiskLevel.NORMAL) {
        const reviewStatus =
          evalResult.riskLevel === AntiCheatRiskLevel.UNDER_REVIEW
            ? EvidenceReviewStatus.PENDING_REVIEW
            : EvidenceReviewStatus.AUTO_FLAGGED;
        const evidencePayload = {
          riskLevel: evalResult.riskLevel,
          suspicionScore: evalResult.suspicionScore,
          confidence: evalResult.confidence,
          signals: evalResult.events as unknown as Prisma.InputJsonValue,
          evidenceSummary: evalResult.evidenceSummary.slice(0, 600),
          reviewStatus,
        };
        const existingEvidence = await tx.antiCheatEvidence.findFirst({
          where: {
            roomId,
            userId,
            reviewStatus: {
              in: [EvidenceReviewStatus.AUTO_FLAGGED, EvidenceReviewStatus.PENDING_REVIEW],
            },
          },
          select: { id: true },
        });
        if (existingEvidence) {
          await tx.antiCheatEvidence.update({
            where: { id: existingEvidence.id },
            data: evidencePayload,
          });
        } else {
          await tx.antiCheatEvidence.create({
            data: {
              roomId,
              userId,
              ...evidencePayload,
            },
          });
        }
      }

      return {
        earlyDisqualified: false as const,
        roomParticipants: room.participants.map((p) => ({ user_id: p.userId })),
        emitPayload: {
          room_id: roomId,
          user_id: userId,
          last_sequence: nextLastSequence,
          distance_meters: nextDistance,
          steps: nextSteps,
          calories: nextCalories,
          avg_speed_kmh: avgSpeedKmh,
          tracking_quality: evalResult.trackingQuality,
          risk_level: evalResult.riskLevel,
          disqualified: evalResult.disqualified,
          disqualification_reason: evalResult.disqualificationReason,
        },
        response: {
          accepted_count: acceptedCount,
          rejected_count: rejectedCount,
          already_processed_count: alreadyProcessedCount,
          last_sequence: nextLastSequence,
          rejected_reasons: rejectedReasons,
          server_time: new Date().toISOString(),
          started_at: room.startedAt?.toISOString() ?? null,
          ended_at: room.endedAt?.toISOString() ?? null,
          validated_distance_meters: nextDistance,
          steps: nextSteps,
          calories: nextCalories,
          tracking_quality: evalResult.trackingQuality,
          risk_level: evalResult.riskLevel,
          disqualified: evalResult.disqualified,
          disqualification_reason: evalResult.disqualificationReason,
        },
      };
    });

    if (!txOutcome.earlyDisqualified) {
      this.emitToRoomAndParticipants(
        { id: roomId, participants: txOutcome.roomParticipants },
        'race:participant:updated',
        txOutcome.emitPayload,
      );
    }

    return txOutcome.response;
  }

  async finishRoom(userId: string, roomId: string) {
    const finishState = await this.prisma.$transaction(async (tx) => {
      if (typeof (tx as any).$queryRaw === 'function') {
        await tx.$queryRaw`SELECT "id" FROM "race_rooms" WHERE "id" = ${roomId}::uuid FOR UPDATE`;
      }

      const room = await tx.raceRoom.findUnique({
        where: { id: roomId },
        include: { participants: { where: { leftAt: null } } },
      });
      if (!room) throw new NotFoundException('Race room not found.');

      const me = room.participants.find((p) => p.userId === userId);
      if (!me) {
        throw new ForbiddenException('You are not a participant in this race room.');
      }

      if (room.status === RaceRoomStatus.COMPLETED) {
        return { shouldFinalize: false };
      }
      if (room.status !== RaceRoomStatus.IN_PROGRESS) {
        throw new ConflictException(`Cannot finish a race room with status ${room.status}.`);
      }

      await tx.raceRoomParticipant.update({
        where: { id: me.id },
        data: { resultSubmitted: true, finishedAt: me.finishedAt ?? new Date() },
      });

      const refreshed = await tx.raceRoomParticipant.findMany({
        where: { roomId, leftAt: null },
      });
      const allSubmitted = refreshed.every((p) => p.resultSubmitted || p.disqualified);
      return { shouldFinalize: allSubmitted };
    });

    if (finishState.shouldFinalize) {
      await this.finalizeRoom(roomId);
    }

    return this.getRoomResults(userId, roomId);
  }

  /**
   * Idempotent room finalization creating authoritative RaceResult records,
   * excluding disqualified / UNDER_REVIEW players from wins/stats/rankings.
   */
  async finalizeRoom(roomId: string) {
    const finalized = await this.prisma.$transaction(async (tx) => {
      if (typeof (tx as any).$queryRaw === 'function') {
        await tx.$queryRaw`SELECT "id" FROM "race_rooms" WHERE "id" = ${roomId}::uuid FOR UPDATE`;
      }

      const room = await tx.raceRoom.findUnique({
        where: { id: roomId },
        include: { participants: { where: { leftAt: null } } },
      });
      if (!room || room.status !== RaceRoomStatus.IN_PROGRESS) {
        return null;
      }

      const now = new Date();
      const effectiveEnd = room.endedAt && room.endedAt <= now ? room.endedAt : now;
      const durationSeconds = room.startedAt
        ? Math.max(1, Math.round((effectiveEnd.getTime() - room.startedAt.getTime()) / 1000))
        : room.durationMinutes * 60;

      const minAllowedMs = room.startedAt ? room.startedAt.getTime() - START_WINDOW_GRACE_MS : null;
      const maxAllowedMs = room.endedAt ? room.endedAt.getTime() + END_WINDOW_GRACE_MS : null;
      const timeWindowFilter: Prisma.RaceProgressPointWhereInput =
        minAllowedMs !== null || maxAllowedMs !== null
          ? {
              recordedAt: {
                ...(minAllowedMs !== null ? { gte: new Date(minAllowedMs) } : {}),
                ...(maxAllowedMs !== null ? { lte: new Date(maxAllowedMs) } : {}),
              },
            }
          : {};

      const canRecomputeFromTelemetry =
        typeof (tx as any).raceProgressPoint?.findMany === 'function';

      const recomputedParticipants = [];
      for (const p of room.participants) {
        if (!canRecomputeFromTelemetry || p.disqualified) {
          recomputedParticipants.push({
            ...p,
            avgSpeedKmh: p.avgSpeedKmh ?? 0,
          });
          continue;
        }

        const storedPoints = await tx.raceProgressPoint.findMany({
          where: { roomId, userId: p.userId, ...timeWindowFilter },
          orderBy: [{ recordedAt: 'asc' }, { sequence: 'asc' }],
        });
        const evalResult = this.antiCheat.evaluateMultiplayerTelemetry(
          storedPoints.map((pt) => ({
            recordedAt: pt.recordedAt,
            latitude: pt.latitude,
            longitude: pt.longitude,
            accuracy: pt.accuracy,
            distanceMeters: pt.distanceMeters,
            steps: pt.steps,
            calories: pt.calories,
            speedKmh: pt.speedKmh,
            accelerationMagnitude: pt.accelerationMagnitude,
            accelerometerFreqHz: pt.accelerometerFreqHz,
            gyroMagnitude: pt.gyroMagnitude,
            activityType: pt.activityType,
            sequence: pt.sequence,
            sampleHash: pt.sampleHash,
            hasStepSensor: pt.hasStepSensor,
            hasGyroSensor: pt.hasGyroSensor,
            mockLocation: pt.mockLocation,
            provider: pt.provider,
          })),
          {
            raceType: room.raceType,
            durationMinutes: room.durationMinutes,
            startTime: room.startedAt,
            fallbackDistanceMeters: 0,
            fallbackSteps: 0,
            fallbackCalories: 0,
          },
        );
        const avgSpeedKmh = Number(
          ((evalResult.verifiedDistanceMeters / durationSeconds) * 3.6).toFixed(2),
        );
        recomputedParticipants.push({
          ...p,
          validatedDistanceMeters: evalResult.verifiedDistanceMeters,
          steps: evalResult.verifiedSteps,
          calories: evalResult.verifiedCalories,
          avgSpeedKmh,
          trackingQuality: evalResult.trackingQuality,
          suspicionScore: evalResult.suspicionScore,
          antiCheatRiskLevel: evalResult.riskLevel,
          disqualified: evalResult.disqualified,
          disqualificationReason: evalResult.disqualificationReason,
        });
      }

      const eligible = recomputedParticipants
        .filter((p) => !p.disqualified && p.antiCheatRiskLevel !== AntiCheatRiskLevel.UNDER_REVIEW)
        .sort(compareParticipantsByRank);

      const posMap = new Map<string, number>();
      eligible.forEach((p, idx) => posMap.set(p.userId, idx + 1));
      const winnerId = eligible[0]?.userId ?? null;

      for (const p of recomputedParticipants) {
        const position = posMap.get(p.userId) ?? null;
        const countedTowardStats =
          !p.disqualified && p.antiCheatRiskLevel !== AntiCheatRiskLevel.UNDER_REVIEW;

        await tx.raceRoomParticipant.update({
          where: { id: p.id },
          data: {
            finalPosition: position,
            finishedAt: p.finishedAt ?? new Date(),
            validatedDistanceMeters: p.validatedDistanceMeters,
            steps: p.steps,
            calories: p.calories,
            avgSpeedKmh: p.avgSpeedKmh,
            trackingQuality: p.trackingQuality,
            suspicionScore: p.suspicionScore,
            antiCheatRiskLevel: p.antiCheatRiskLevel,
            disqualified: p.disqualified,
            disqualificationReason: p.disqualificationReason,
          },
        });

        await tx.raceResult.upsert({
          where: { roomId_userId: { roomId, userId: p.userId } },
          create: {
            roomId,
            userId: p.userId,
            finalPosition: position,
            distanceMeters: p.validatedDistanceMeters,
            steps: p.steps,
            calories: p.calories,
            avgSpeedKmh: p.avgSpeedKmh,
            durationSeconds,
            antiCheatRiskLevel: p.antiCheatRiskLevel,
            suspicionScore: p.suspicionScore,
            disqualified: p.disqualified,
            disqualificationReason: p.disqualificationReason,
            countedTowardStats,
          },
          update: {
            finalPosition: position,
            distanceMeters: p.validatedDistanceMeters,
            steps: p.steps,
            calories: p.calories,
            avgSpeedKmh: p.avgSpeedKmh,
            durationSeconds,
            antiCheatRiskLevel: p.antiCheatRiskLevel,
            suspicionScore: p.suspicionScore,
            disqualified: p.disqualified,
            disqualificationReason: p.disqualificationReason,
            countedTowardStats,
          },
        });

        if (!room.statsApplied && countedTowardStats) {
          const user = await tx.user.findUnique({ where: { id: p.userId } });
          if (user) {
            const newDistance = user.totalDistanceMeters + p.validatedDistanceMeters;
            const levelProgress = calculateLevelProgress(newDistance);
            await tx.user.update({
              where: { id: p.userId },
              data: {
                totalDistanceMeters: newDistance,
                totalCalories: user.totalCalories + p.calories,
                racesCompleted: user.racesCompleted + 1,
                totalWins: user.totalWins + (winnerId === p.userId ? 1 : 0),
                level: levelProgress.level,
              },
            });
          }
        }
      }

      return tx.raceRoom.update({
        where: { id: roomId },
        data: {
          status: RaceRoomStatus.COMPLETED,
          endedAt: effectiveEnd,
          winnerId,
          statsApplied: true,
        },
        include: ROOM_INCLUDE,
      });
    });

    if (finalized) {
      await this.redis?.deleteByPrefix('leaderboards:');
      const results = await this.buildResultsPayload(roomId);
      const formattedFinal = this.formatRoom(finalized);
      this.emitToRoomAndParticipants(formattedFinal, 'race:finished', {
        room_id: roomId,
        winner_id: finalized.winnerId,
        room: formattedFinal,
        results,
      });
      this.emitToPortalIfPublic(formattedFinal, 'race:finished', {
        room_id: roomId,
        winner_id: finalized.winnerId,
      });
    }

    return finalized;
  }

  async getRoomResults(viewerId: string, roomId: string) {
    const room = await this.prisma.raceRoom.findUnique({
      where: { id: roomId },
      include: { participants: true },
    });
    if (!room) throw new NotFoundException('Race room not found.');
    const isMember = room.participants.some((p) => p.userId === viewerId);
    if (!isMember) {
      await this.assertRoomVisibilityAccess(viewerId, room.id, room.creatorId, room.visibility);
    }
    return {
      room_id: room.id,
      room_name: room.roomName,
      status: room.status,
      winner_id: room.winnerId,
      started_at: room.startedAt?.toISOString() ?? null,
      ended_at: room.endedAt?.toISOString() ?? null,
      results: await this.buildResultsPayload(roomId),
    };
  }

  /**
   * Periodic lifecycle tick: transitions COUNTDOWN → IN_PROGRESS, finalizes elapsed
   * IN_PROGRESS rooms, and expires stale waiting rooms & pending invitations.
   */
  async processLifecycleTick() {
    const now = new Date();
    let startedCount = 0;
    let finalizedCount = 0;
    let expiredCount = 0;

    // 1. Transition COUNTDOWN → IN_PROGRESS when countdown elapses
    const countingDown = await this.prisma.raceRoom.findMany({
      where: {
        status: RaceRoomStatus.COUNTDOWN,
        countdownStartedAt: { not: null },
      },
      include: ROOM_INCLUDE,
    });
    for (const room of countingDown) {
      try {
        const targetStartAt =
          room.startedAt ??
          new Date(
            (room.countdownStartedAt?.getTime() ?? now.getTime()) +
              room.countdownSeconds * 1000,
          );
        if (now.getTime() >= targetStartAt.getTime()) {
          // Preserve the original immutable startedAt and endedAt set when the host pressed Start
          const targetEndAt =
            room.endedAt ??
            new Date(targetStartAt.getTime() + room.durationMinutes * 60 * 1000);
          const claimed = await this.prisma.raceRoom.updateMany({
            where: { id: room.id, status: RaceRoomStatus.COUNTDOWN },
            data: {
              status: RaceRoomStatus.IN_PROGRESS,
              startedAt: targetStartAt,
              endedAt: targetEndAt,
            },
          });
          if (claimed.count === 0) continue;
          const started = await this.prisma.raceRoom.findUnique({
            where: { id: room.id },
            include: ROOM_INCLUDE,
          });
          if (!started) continue;
          const formatted = this.formatRoom(started);
          this.emitToRoomAndParticipants(formatted, 'race:started', formatted);
          this.emitToRoomAndParticipants(formatted, 'race:room:updated', formatted);
          this.emitToPortalIfPublic(formatted, 'race:room:updated', formatted);
          startedCount++;
        }
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        this.logger.error(`Failed to start countdown room ${room.id}: ${msg}`);
      }
    }

    // 2. Finalize elapsed IN_PROGRESS rooms
    const elapsed = await this.prisma.raceRoom.findMany({
      where: {
        status: RaceRoomStatus.IN_PROGRESS,
        endedAt: { lte: now },
      },
      select: { id: true },
    });
    for (const r of elapsed) {
      try {
        const fin = await this.finalizeRoom(r.id);
        if (fin) finalizedCount++;
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        this.logger.error(`Failed to finalize elapsed room ${r.id}: ${msg}`);
      }
    }

    // 3. Expire stale waiting rooms (conditional updateMany prevents overwriting a concurrent Start)
    const stale = await this.prisma.raceRoom.findMany({
      where: {
        status: {
          in: [
            RaceRoomStatus.WAITING_FOR_PLAYERS,
            RaceRoomStatus.FULL,
            RaceRoomStatus.READY,
          ],
        },
        expiresAt: { lte: now },
      },
      include: { participants: { where: { leftAt: null }, select: { userId: true } } },
    });
    for (const r of stale) {
      try {
        const claimed = await this.prisma.raceRoom.updateMany({
          where: {
            id: r.id,
            status: {
              in: [
                RaceRoomStatus.WAITING_FOR_PLAYERS,
                RaceRoomStatus.FULL,
                RaceRoomStatus.READY,
              ],
            },
          },
          data: { status: RaceRoomStatus.EXPIRED },
        });
        if (claimed.count === 0) continue;
        this.emitToRoomAndParticipants(
          { id: r.id, participants: r.participants.map((p) => ({ user_id: p.userId })) },
          'race:cancelled',
          {
            room_id: r.id,
            status: RaceRoomStatus.EXPIRED,
            reason: 'Room expired while waiting for players.',
          },
        );
        this.emitToPortalIfPublic(
          { visibility: r.visibility, invite_only: r.inviteOnly },
          'race:cancelled',
          {
            room_id: r.id,
            status: RaceRoomStatus.EXPIRED,
          },
        );
        expiredCount++;
      } catch (err) {
        const msg = err instanceof Error ? err.message : String(err);
        this.logger.error(`Failed to expire stale room ${r.id}: ${msg}`);
      }
    }

    // 4. Expire stale pending invitations
    await this.prisma.raceInvitation.updateMany({
      where: {
        status: RaceInvitationStatus.PENDING,
        expiresAt: { lte: now },
      },
      data: { status: RaceInvitationStatus.EXPIRED },
    });

    return { startedCount, finalizedCount, expiredCount };
  }

  private async buildResultsPayload(roomId: string) {
    const rows = await this.prisma.raceResult.findMany({
      where: { roomId },
      include: {
        user: {
          select: {
            id: true,
            displayName: true,
            username: true,
            level: true,
          },
        },
      },
      orderBy: [{ disqualified: 'asc' }, { finalPosition: 'asc' }, { distanceMeters: 'desc' }],
    });

    const sortedRows = [...rows].sort((a, b) =>
      compareParticipantsByRank(
        {
          userId: a.userId,
          validatedDistanceMeters: a.distanceMeters,
          steps: a.steps,
          disqualified: a.disqualified,
          antiCheatRiskLevel: a.antiCheatRiskLevel,
        },
        {
          userId: b.userId,
          validatedDistanceMeters: b.distanceMeters,
          steps: b.steps,
          disqualified: b.disqualified,
          antiCheatRiskLevel: b.antiCheatRiskLevel,
        },
      ),
    );

    return sortedRows.map((r) => ({
      user_id: r.userId,
      display_name: r.user.displayName,
      username: r.user.username,
      level: r.user.level,
      final_position: r.finalPosition,
      distance_meters: Number(r.distanceMeters.toFixed(1)),
      steps: r.steps,
      calories: Number(r.calories.toFixed(1)),
      avg_speed_kmh: Number(r.avgSpeedKmh.toFixed(2)),
      duration_seconds: r.durationSeconds,
      risk_level: r.antiCheatRiskLevel,
      disqualified: r.disqualified,
      disqualification_reason: r.disqualificationReason,
      counted_toward_stats: r.countedTowardStats,
      completed_at: r.completedAt.toISOString(),
    }));
  }

  private formatRoom(room: Prisma.RaceRoomGetPayload<{ include: typeof ROOM_INCLUDE }>) {
    const rankedParticipants = [...room.participants].sort((a, b) =>
      compareParticipantsByRank(
        {
          userId: a.userId,
          validatedDistanceMeters: a.validatedDistanceMeters,
          steps: a.steps,
          disqualified: a.disqualified,
          antiCheatRiskLevel: a.antiCheatRiskLevel,
        },
        {
          userId: b.userId,
          validatedDistanceMeters: b.validatedDistanceMeters,
          steps: b.steps,
          disqualified: b.disqualified,
          antiCheatRiskLevel: b.antiCheatRiskLevel,
        },
      ),
    );
    const rankMap = new Map<string, number | null>();
    let nextRank = 1;
    for (const p of rankedParticipants) {
      const tier = getParticipantEligibilityTier({
        disqualified: p.disqualified,
        antiCheatRiskLevel: p.antiCheatRiskLevel,
      });
      rankMap.set(p.userId, tier === 0 ? nextRank++ : null);
    }

    return {
      id: room.id,
      room_name: room.roomName,
      race_type: room.raceType,
      duration_minutes: room.durationMinutes,
      capacity: room.capacity,
      participant_count: room.participants.length,
      visibility: room.visibility,
      invite_only: room.inviteOnly,
      status: room.status,
      invite_code: room.inviteCode,
      conversation_id: room.conversationId ?? null,
      countdown_seconds: room.countdownSeconds,
      countdown_started_at: room.countdownStartedAt?.toISOString() ?? null,
      started_at: room.startedAt?.toISOString() ?? null,
      ended_at: room.endedAt?.toISOString() ?? null,
      expires_at: room.expiresAt.toISOString(),
      server_time: new Date().toISOString(),
      winner_id: room.winnerId,
      creator: {
        id: room.creator.id,
        display_name: room.creator.displayName,
        username: room.creator.username,
        level: room.creator.level,
        online: room.creator.showOnlineStatus
          ? (this.realtime?.isUserOnline(room.creator.id) ?? false)
          : false,
      },
      participants: room.participants.map((p) => ({
        user_id: p.userId,
        display_name: p.user.displayName,
        username: p.user.username,
        level: p.user.level,
        role: p.role,
        is_ready: p.isReady,
        is_connected: p.isConnected,
        online: p.user.showOnlineStatus
          ? (this.realtime?.isUserOnline(p.userId) ?? false)
          : false,
        last_sequence: p.lastSequence ?? -1,
        rank: rankMap.get(p.userId) ?? null,
        distance_meters: Number(p.validatedDistanceMeters.toFixed(1)),
        steps: p.steps,
        calories: Number(p.calories.toFixed(1)),
        avg_speed_kmh: Number(p.avgSpeedKmh.toFixed(2)),
        tracking_quality: p.trackingQuality,
        risk_level: p.antiCheatRiskLevel,
        disqualified: p.disqualified,
        disqualification_reason: p.disqualificationReason,
        final_position: p.finalPosition,
        result_submitted: p.resultSubmitted,
      })),
      created_at: room.createdAt.toISOString(),
      updated_at: room.updatedAt.toISOString(),
    };
  }

  /**
   * Emits an event to both the shared `race_room:${id}` channel AND each active
   * participant's personal `user:${userId}` channel so no device misses start,
   * countdown, or progress updates due to subscription race conditions.
   */
  private emitToRoomAndParticipants(
    room: { id: string; participants: Array<{ user_id: string }> },
    event: string,
    payload: unknown,
  ) {
    this.realtime?.emitToRaceRoom(room.id, event, payload);
    const seen = new Set<string>();
    for (const p of room.participants) {
      if (!p.user_id || seen.has(p.user_id)) continue;
      seen.add(p.user_id);
      this.realtime?.emitToUser(p.user_id, event, payload);
    }
  }

  private emitToPortalIfPublic(
    room: { visibility: RaceRoomVisibility; invite_only?: boolean; inviteOnly?: boolean },
    event: string,
    payload: unknown,
  ) {
    const isInviteOnly = room.invite_only ?? room.inviteOnly ?? false;
    if (room.visibility === RaceRoomVisibility.PUBLIC && !isInviteOnly) {
      this.realtime?.emitToPortal(event, payload);
    }
  }

  private async assertRoomVisibilityAccess(
    viewerId: string,
    roomId: string,
    creatorId: string,
    visibility: RaceRoomVisibility,
  ) {
    if (visibility === RaceRoomVisibility.PRIVATE) {
      const invited = await this.prisma.raceInvitation.findFirst({
        where: { roomId, inviteeId: viewerId },
        select: { id: true },
      });
      if (!invited) {
        throw new ForbiddenException('You do not have access to this private race room.');
      }
      return;
    }
    if (visibility === RaceRoomVisibility.FRIENDS_ONLY) {
      const friendship = await this.prisma.friendship.findFirst({
        where: {
          status: FriendshipStatus.ACCEPTED,
          OR: [
            { requesterId: viewerId, addresseeId: creatorId },
            { requesterId: creatorId, addresseeId: viewerId },
          ],
        },
        select: { id: true },
      });
      if (!friendship) {
        throw new ForbiddenException('This race room is for friends only.');
      }
    }
  }
}

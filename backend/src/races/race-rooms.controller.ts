import {
  Body,
  Controller,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Post,
  UseGuards,
} from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import { Throttle } from '@nestjs/throttler';
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import { NonGuestGuard } from '../common/guards/non-guest.guard';
import {
  CreateRaceRoomDto,
  CreateRoomInvitationsDto,
  JoinRoomByCodeDto,
  SetRoomReadyDto,
  SubmitRoomSamplesDto,
} from './dto/race-rooms.dto';
import { RaceRoomsService } from './race-rooms.service';

@ApiTags('Race Rooms')
@ApiBearerAuth()
@Controller()
export class RaceRoomsController {
  constructor(private readonly raceRooms: RaceRoomsService) {}

  @Get('race-rooms')
  @ApiOperation({ summary: 'List active race rooms visible to the authenticated user' })
  async listPortal(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.raceRooms.listPortalRooms(user.id);
    return { success: true, data };
  }

  @Get('race-rooms/my')
  @ApiOperation({ summary: 'List race rooms the authenticated user has participated in' })
  async listMy(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.raceRooms.listMyRooms(user.id);
    return { success: true, data };
  }

  @Get('race-rooms/active')
  @ApiOperation({ summary: 'Get the authenticated user active COUNTDOWN or IN_PROGRESS race room for reconnect recovery' })
  async getActiveRoom(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.raceRooms.getActiveRoomForUser(user.id);
    return { success: true, data };
  }

  @Get('race-rooms/:roomId/conversation')
  @ApiOperation({ summary: 'Get or initialize the persistent GROUP conversation linked to a race room' })
  async getRoomConversation(
    @CurrentUser() user: AuthenticatedUser,
    @Param('roomId', ParseUUIDPipe) roomId: string,
  ) {
    const data = await this.raceRooms.ensureRoomConversation(user.id, roomId);
    return { success: true, data };
  }

  @Get('race-rooms/:roomId')
  @ApiOperation({ summary: 'Get race room details and live participant state' })
  async getRoom(
    @CurrentUser() user: AuthenticatedUser,
    @Param('roomId', ParseUUIDPipe) roomId: string,
  ) {
    const data = await this.raceRooms.getRoom(user.id, roomId);
    return { success: true, data };
  }

  @UseGuards(NonGuestGuard)
  @Post('race-rooms')
  @ApiOperation({ summary: 'Create a 2, 3, or 4 player multiplayer race room' })
  async createRoom(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: CreateRaceRoomDto,
  ) {
    const data = await this.raceRooms.createRoom(user.id, dto);
    return { success: true, data, message: 'Race room created' };
  }

  @UseGuards(NonGuestGuard)
  @HttpCode(HttpStatus.OK)
  @Post('race-rooms/join-by-code')
  @ApiOperation({ summary: 'Join a race room atomically using its invite code' })
  async joinByCode(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: JoinRoomByCodeDto,
  ) {
    const data = await this.raceRooms.joinByCode(user.id, dto.invite_code);
    return { success: true, data, message: 'Joined race room' };
  }

  @UseGuards(NonGuestGuard)
  @HttpCode(HttpStatus.OK)
  @Post('race-rooms/:roomId/join')
  @ApiOperation({ summary: 'Join a race room atomically (enforces 2-4 player capacity)' })
  async joinRoom(
    @CurrentUser() user: AuthenticatedUser,
    @Param('roomId', ParseUUIDPipe) roomId: string,
  ) {
    const data = await this.raceRooms.joinRoom(user.id, roomId);
    return { success: true, data, message: 'Joined race room' };
  }

  @UseGuards(NonGuestGuard)
  @HttpCode(HttpStatus.OK)
  @Post('race-rooms/:roomId/leave')
  @ApiOperation({ summary: 'Leave a race room before it starts' })
  async leaveRoom(
    @CurrentUser() user: AuthenticatedUser,
    @Param('roomId', ParseUUIDPipe) roomId: string,
  ) {
    const data = await this.raceRooms.leaveRoom(user.id, roomId);
    return { success: true, data, message: 'Left race room' };
  }

  @UseGuards(NonGuestGuard)
  @HttpCode(HttpStatus.OK)
  @Post('race-rooms/:roomId/ready')
  @ApiOperation({ summary: 'Set participant readiness state' })
  async setReady(
    @CurrentUser() user: AuthenticatedUser,
    @Param('roomId', ParseUUIDPipe) roomId: string,
    @Body() dto: SetRoomReadyDto,
  ) {
    const data = await this.raceRooms.setReady(user.id, roomId, dto.is_ready);
    return { success: true, data };
  }

  @UseGuards(NonGuestGuard)
  @HttpCode(HttpStatus.OK)
  @Post('race-rooms/:roomId/start')
  @ApiOperation({ summary: 'Host starts race countdown when at least 2 players joined and all participants are ready' })
  async startEarly(
    @CurrentUser() user: AuthenticatedUser,
    @Param('roomId', ParseUUIDPipe) roomId: string,
  ) {
    const data = await this.raceRooms.startCountdownEarly(user.id, roomId);
    return { success: true, data };
  }

  @UseGuards(NonGuestGuard)
  @HttpCode(HttpStatus.OK)
  @Post('race-rooms/:roomId/cancel')
  @ApiOperation({ summary: 'Creator cancels a race room before it starts' })
  async cancelRoom(
    @CurrentUser() user: AuthenticatedUser,
    @Param('roomId', ParseUUIDPipe) roomId: string,
  ) {
    const data = await this.raceRooms.cancelRoom(user.id, roomId);
    return { success: true, data, message: 'Race room cancelled' };
  }

  @UseGuards(NonGuestGuard)
  @Post('race-rooms/:roomId/invitations')
  @ApiOperation({ summary: 'Invite users/friends into a race room' })
  async sendInvitations(
    @CurrentUser() user: AuthenticatedUser,
    @Param('roomId', ParseUUIDPipe) roomId: string,
    @Body() dto: CreateRoomInvitationsDto,
  ) {
    const data = await this.raceRooms.sendInvitations(user.id, roomId, dto);
    return { success: true, data, message: 'Invitations sent' };
  }

  @Get('race-invitations/pending')
  @ApiOperation({ summary: 'List pending race invitations for the authenticated user' })
  async listPendingInvitations(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.raceRooms.listPendingInvitations(user.id);
    return { success: true, data };
  }

  @UseGuards(NonGuestGuard)
  @HttpCode(HttpStatus.OK)
  @Post('race-invitations/:invitationId/accept')
  @ApiOperation({ summary: 'Accept a race invitation and atomically join the room' })
  async acceptInvitation(
    @CurrentUser() user: AuthenticatedUser,
    @Param('invitationId', ParseUUIDPipe) invitationId: string,
  ) {
    const data = await this.raceRooms.respondToInvitation(user.id, invitationId, true);
    return { success: true, data, message: 'Invitation accepted' };
  }

  @UseGuards(NonGuestGuard)
  @HttpCode(HttpStatus.OK)
  @Post('race-invitations/:invitationId/decline')
  @ApiOperation({ summary: 'Decline a race invitation' })
  async declineInvitation(
    @CurrentUser() user: AuthenticatedUser,
    @Param('invitationId', ParseUUIDPipe) invitationId: string,
  ) {
    const data = await this.raceRooms.respondToInvitation(user.id, invitationId, false);
    return { success: true, data, message: 'Invitation declined' };
  }

  @Throttle({ default: { limit: 60, ttl: 60_000 } })
  @UseGuards(NonGuestGuard)
  @HttpCode(HttpStatus.OK)
  @Post('race-rooms/:roomId/samples')
  @ApiOperation({ summary: 'Submit batched multiplayer telemetry samples with anti-cheat validation' })
  async submitSamples(
    @CurrentUser() user: AuthenticatedUser,
    @Param('roomId', ParseUUIDPipe) roomId: string,
    @Body() dto: SubmitRoomSamplesDto,
  ) {
    const data = await this.raceRooms.submitSamples(user.id, roomId, dto.samples);
    return { success: true, data };
  }

  @UseGuards(NonGuestGuard)
  @HttpCode(HttpStatus.OK)
  @Post('race-rooms/:roomId/finish')
  @ApiOperation({ summary: 'Mark participant finished and finalize room when all complete' })
  async finishRoom(
    @CurrentUser() user: AuthenticatedUser,
    @Param('roomId', ParseUUIDPipe) roomId: string,
  ) {
    const data = await this.raceRooms.finishRoom(user.id, roomId);
    return { success: true, data };
  }

  @Get('race-rooms/:roomId/results')
  @ApiOperation({ summary: 'Get authoritative standings and verification status for a race room' })
  async getResults(
    @CurrentUser() user: AuthenticatedUser,
    @Param('roomId', ParseUUIDPipe) roomId: string,
  ) {
    const data = await this.raceRooms.getRoomResults(user.id, roomId);
    return { success: true, data };
  }
}

import {
  Body,
  Controller,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Post,
} from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import { Throttle } from '@nestjs/throttler';
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import { CallsService } from './calls.service';
import { StartCallDto } from './dto/calls.dto';

@ApiTags('Calls (LiveKit)')
@ApiBearerAuth()
@Controller('calls')
export class CallsController {
  constructor(private readonly callsService: CallsService) {}

  @Get('active')
  @ApiOperation({ summary: 'List active or ringing calls involving the current user' })
  async getActiveCalls(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.callsService.getActiveCalls(user.id);
    return { success: true, data };
  }

  @Throttle({ default: { limit: 20, ttl: 60_000 } })
  @Post()
  @ApiOperation({ summary: 'Start a 1:1 or group audio/video call and issue a short-lived LiveKit token' })
  async startCall(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: StartCallDto,
  ) {
    const data = await this.callsService.startCall(user.id, dto);
    return { success: true, data, message: 'Call started' };
  }

  @HttpCode(HttpStatus.OK)
  @Post(':callId/accept')
  @ApiOperation({ summary: 'Accept an incoming call and receive a short-lived LiveKit token' })
  async acceptCall(
    @CurrentUser() user: AuthenticatedUser,
    @Param('callId', ParseUUIDPipe) callId: string,
  ) {
    const data = await this.callsService.acceptCall(user.id, callId);
    return { success: true, data };
  }

  @HttpCode(HttpStatus.OK)
  @Post(':callId/reject')
  @ApiOperation({ summary: 'Decline an incoming call' })
  async rejectCall(
    @CurrentUser() user: AuthenticatedUser,
    @Param('callId', ParseUUIDPipe) callId: string,
  ) {
    const data = await this.callsService.rejectCall(user.id, callId);
    return { success: true, data };
  }

  @HttpCode(HttpStatus.OK)
  @Post(':callId/end')
  @ApiOperation({ summary: 'Leave or end an active call session' })
  async endCall(
    @CurrentUser() user: AuthenticatedUser,
    @Param('callId', ParseUUIDPipe) callId: string,
  ) {
    const data = await this.callsService.endCall(user.id, callId);
    return { success: true, data };
  }
}

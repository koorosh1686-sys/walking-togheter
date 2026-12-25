import {
  Body,
  Controller,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Post,
  Query,
} from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import { Throttle } from '@nestjs/throttler';
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import { OptionalAuth } from '../common/decorators/public.decorator';
import { PaginationQueryDto } from '../common/dto/pagination.dto';
import {
  CreateRaceDto,
  JoinByCodeDto,
  ProgressUpdateDto,
  SubmitFinalResultDto,
  SyncCompletedRaceDto,
} from './dto/races.dto';
import { RacesService } from './races.service';

@ApiTags('Races')
@ApiBearerAuth()
@Controller('races')
export class RacesController {
  constructor(private readonly racesService: RacesService) {}

  @Post()
  @ApiOperation({ summary: 'Create a Sprint, 24h Endurance, Solo, or Friendly race' })
  async createRace(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: CreateRaceDto,
  ) {
    const data = await this.racesService.createRace(user, dto);
    return { success: true, data, message: 'Race created successfully' };
  }

  @OptionalAuth()
  @Get('live')
  @ApiOperation({ summary: 'Get currently active public races (plus personal and friend races when authenticated)' })
  async getLiveRaces(@CurrentUser() user?: AuthenticatedUser) {
    const data = await this.racesService.getLiveRaces(user?.id);
    return { success: true, data };
  }

  @Get('history')
  @ApiOperation({ summary: 'Get paginated race history for the current user' })
  async getHistory(
    @CurrentUser() user: AuthenticatedUser,
    @Query() query: PaginationQueryDto,
  ) {
    const data = await this.racesService.getMyRaceHistory(user.id, query);
    return { success: true, data };
  }

  @HttpCode(HttpStatus.OK)
  @Post('sync')
  @ApiOperation({ summary: 'Idempotently sync a completed mobile race with server validation' })
  async syncRace(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: SyncCompletedRaceDto,
  ) {
    const data = await this.racesService.syncCompletedRace(user.id, dto);
    return { success: true, data, message: 'Race synced' };
  }

  @HttpCode(HttpStatus.OK)
  @Post('join-by-code')
  @ApiOperation({ summary: 'Join a waiting race using its short invite code' })
  async joinByCode(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: JoinByCodeDto,
  ) {
    const data = await this.racesService.joinByInviteCode(
      user.id,
      dto.invite_code,
    );
    return { success: true, data, message: 'Joined race successfully' };
  }

  @Get(':raceId')
  @ApiOperation({ summary: 'Get details for a specific race' })
  async getRace(
    @CurrentUser() user: AuthenticatedUser,
    @Param('raceId', ParseUUIDPipe) raceId: string,
  ) {
    const data = await this.racesService.getRaceById(user.id, raceId);
    return { success: true, data };
  }

  @HttpCode(HttpStatus.OK)
  @Post(':raceId/accept')
  @ApiOperation({ summary: 'Accept a race invitation' })
  async acceptInvitation(
    @CurrentUser() user: AuthenticatedUser,
    @Param('raceId', ParseUUIDPipe) raceId: string,
  ) {
    const data = await this.racesService.acceptInvitation(user.id, raceId);
    return { success: true, data, message: 'Race invitation accepted' };
  }

  @HttpCode(HttpStatus.OK)
  @Post(':raceId/ready')
  @ApiOperation({ summary: 'Mark yourself ready; race becomes active once both players are ready' })
  async markReady(
    @CurrentUser() user: AuthenticatedUser,
    @Param('raceId', ParseUUIDPipe) raceId: string,
  ) {
    const data = await this.racesService.markReady(user.id, raceId);
    return { success: true, data, message: 'Readiness updated' };
  }

  @HttpCode(HttpStatus.OK)
  @Post(':raceId/cancel')
  @ApiOperation({ summary: 'Cancel a waiting race (creator only, before active)' })
  async cancelRace(
    @CurrentUser() user: AuthenticatedUser,
    @Param('raceId', ParseUUIDPipe) raceId: string,
  ) {
    const data = await this.racesService.cancelRace(user.id, raceId);
    return { success: true, data, message: 'Race cancelled' };
  }

  @Throttle({ default: { limit: 30, ttl: 60_000 } })
  @HttpCode(HttpStatus.OK)
  @Post(':raceId/progress')
  @ApiOperation({ summary: 'Submit live GPS & sensor progress update (every 10-15s)' })
  async submitProgress(
    @CurrentUser() user: AuthenticatedUser,
    @Param('raceId', ParseUUIDPipe) raceId: string,
    @Body() dto: ProgressUpdateDto,
  ) {
    const data = await this.racesService.recordProgress(
      user.id,
      raceId,
      dto,
      false,
    );
    return { success: true, data, message: 'Progress recorded' };
  }

  @HttpCode(HttpStatus.OK)
  @Post(':raceId/finish')
  @ApiOperation({ summary: 'Submit final telemetry and trigger server anti-cheat finalization' })
  async finishRace(
    @CurrentUser() user: AuthenticatedUser,
    @Param('raceId', ParseUUIDPipe) raceId: string,
    @Body() dto: SubmitFinalResultDto,
  ) {
    const data = await this.racesService.submitFinalResult(user.id, raceId, dto);
    return { success: true, data, message: 'Final result processed' };
  }
}

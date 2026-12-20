import { Controller, Get, Query } from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import { Public } from '../common/decorators/public.decorator';
import { LeaderboardQueryDto } from './dto/leaderboards.dto';
import { LeaderboardsService } from './leaderboards.service';

@ApiTags('Leaderboards')
@ApiBearerAuth()
@Controller('leaderboards')
export class LeaderboardsController {
  constructor(private readonly leaderboardsService: LeaderboardsService) {}

  @Public()
  @Get('distance')
  @ApiOperation({ summary: 'Top users by total distance (paginated, optional weekly/monthly filter)' })
  async topByDistance(@Query() query: LeaderboardQueryDto) {
    const data = await this.leaderboardsService.getLeaderboard('distance', query);
    return { success: true, data };
  }

  @Public()
  @Get('wins')
  @ApiOperation({ summary: 'Top users by total wins (paginated, optional weekly/monthly filter)' })
  async topByWins(@Query() query: LeaderboardQueryDto) {
    const data = await this.leaderboardsService.getLeaderboard('wins', query);
    return { success: true, data };
  }

  @Public()
  @Get('level')
  @ApiOperation({ summary: 'Top users by level (paginated, optional weekly/monthly filter)' })
  async topByLevel(@Query() query: LeaderboardQueryDto) {
    const data = await this.leaderboardsService.getLeaderboard('level', query);
    return { success: true, data };
  }
}

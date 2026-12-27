import {
  Body,
  Controller,
  Delete,
  Get,
  Param,
  ParseUUIDPipe,
  Patch,
  Query,
} from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiQuery, ApiTags } from '@nestjs/swagger';
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import {
  UpdateLocaleDto,
  UpdateProfileDto,
} from './dto/users.dto';
import { UsersService } from './users.service';

@ApiTags('Users')
@ApiBearerAuth()
@Controller('users')
export class UsersController {
  constructor(private readonly usersService: UsersService) {}

  @Get('me')
  @ApiOperation({ summary: 'Get the authenticated user profile' })
  async getMe(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.usersService.getMe(user.id);
    return { success: true, data };
  }

  @Patch('me')
  @ApiOperation({
    summary: 'Update display name, username, bio, privacy settings, weight, daily goal, or locale',
  })
  async updateMe(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: UpdateProfileDto,
  ) {
    const data = await this.usersService.updateMe(user.id, dto);
    return { success: true, data, message: 'Profile updated successfully' };
  }

  @Get('me/locale')
  @ApiOperation({ summary: 'Get the authenticated user preferred locale' })
  async getMyLocale(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.usersService.getLocale(user.id);
    return { success: true, data };
  }

  @Patch('me/locale')
  @ApiOperation({ summary: 'Update the authenticated user preferred locale' })
  async updateMyLocale(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: UpdateLocaleDto,
  ) {
    const data = await this.usersService.updateLocale(user.id, dto.preferred_locale);
    return { success: true, data };
  }

  @Delete('me')
  @ApiOperation({
    summary: 'Permanently delete the authenticated user account and associated data',
  })
  async deleteMe(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.usersService.deleteMe(user.id);
    return { success: true, data, message: 'Account deleted' };
  }

  @Get('me/stats')
  @ApiOperation({ summary: 'Get personal statistics and 10km level progress' })
  async getMyStats(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.usersService.getUserStats(user.id);
    return { success: true, data };
  }

  @Get('search')
  @ApiOperation({ summary: 'Search users by username, friend code, or display name' })
  @ApiQuery({ name: 'q', required: true })
  async searchUsers(
    @CurrentUser() user: AuthenticatedUser,
    @Query('q') query = '',
  ) {
    const data = await this.usersService.searchUsers(user.id, query);
    return { success: true, data };
  }

  @Get(':userId/profile')
  @ApiOperation({ summary: 'Get another user public profile with relationship and presence status' })
  async getPublicProfile(
    @CurrentUser() user: AuthenticatedUser,
    @Param('userId', ParseUUIDPipe) targetUserId: string,
  ) {
    const data = await this.usersService.getPublicProfile(user.id, targetUserId);
    return { success: true, data };
  }
}

import { Body, Controller, Delete, Get, Patch } from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import { UpdateProfileDto } from './dto/users.dto';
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
  @ApiOperation({ summary: 'Update display name, avatar URL, bio, weight, or daily goal' })
  async updateMe(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: UpdateProfileDto,
  ) {
    const data = await this.usersService.updateMe(user.id, dto);
    return { success: true, data, message: 'Profile updated successfully' };
  }

  @Delete('me')
  @ApiOperation({ summary: 'Permanently delete the authenticated user account and associated data' })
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
}

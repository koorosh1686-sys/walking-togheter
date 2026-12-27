import {
  Body,
  Controller,
  Delete,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Post,
  Query,
  UseGuards,
} from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiQuery, ApiTags } from '@nestjs/swagger';
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import { NonGuestGuard } from '../common/guards/non-guest.guard';
import { SendFriendRequestDto } from './dto/friends.dto';
import { FriendListFilter, FriendsService } from './friends.service';

@ApiTags('Friends')
@ApiBearerAuth()
@UseGuards(NonGuestGuard)
@Controller('friends')
export class FriendsController {
  constructor(private readonly friendsService: FriendsService) {}

  @Get()
  @ApiOperation({ summary: 'List accepted friends with real-time online status' })
  @ApiQuery({ name: 'filter', required: false, enum: ['all', 'online', 'offline'] })
  async listFriends(
    @CurrentUser() user: AuthenticatedUser,
    @Query('filter') filter: string = 'all',
  ) {
    const normalized: FriendListFilter =
      filter === 'online' || filter === 'offline' ? filter : 'all';
    const data = await this.friendsService.listFriends(user.id, normalized);
    return { success: true, data };
  }

  @Get('requests/pending')
  @ApiOperation({ summary: 'List incoming and outgoing pending friend requests' })
  async listPending(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.friendsService.listPendingRequests(user.id);
    return { success: true, data };
  }

  @Post('requests')
  @ApiOperation({ summary: 'Send a friend request by user_id, friend_code, or username' })
  async sendRequest(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: SendFriendRequestDto,
  ) {
    const data = await this.friendsService.sendRequest(user.id, dto);
    return { success: true, data, message: 'Friend request sent' };
  }

  @HttpCode(HttpStatus.OK)
  @Post('requests/:requestId/accept')
  @ApiOperation({ summary: 'Accept a pending friend request' })
  async accept(
    @CurrentUser() user: AuthenticatedUser,
    @Param('requestId', ParseUUIDPipe) requestId: string,
  ) {
    const data = await this.friendsService.respondToRequest(
      user.id,
      requestId,
      true,
    );
    return { success: true, data, message: 'Friend request accepted' };
  }

  @HttpCode(HttpStatus.OK)
  @Post('requests/:requestId/reject')
  @ApiOperation({ summary: 'Reject a pending friend request' })
  async reject(
    @CurrentUser() user: AuthenticatedUser,
    @Param('requestId', ParseUUIDPipe) requestId: string,
  ) {
    const data = await this.friendsService.respondToRequest(
      user.id,
      requestId,
      false,
    );
    return { success: true, data, message: 'Friend request rejected' };
  }

  @HttpCode(HttpStatus.OK)
  @Post('requests/:requestId/cancel')
  @ApiOperation({ summary: 'Cancel an outgoing pending friend request' })
  async cancel(
    @CurrentUser() user: AuthenticatedUser,
    @Param('requestId', ParseUUIDPipe) requestId: string,
  ) {
    const data = await this.friendsService.cancelOutgoingRequest(
      user.id,
      requestId,
    );
    return { success: true, data, message: 'Friend request cancelled' };
  }

  @Get('blocked')
  @ApiOperation({ summary: 'List users blocked by the authenticated user' })
  async listBlocked(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.friendsService.listBlockedUsers(user.id);
    return { success: true, data };
  }

  @HttpCode(HttpStatus.OK)
  @Post('block/:userId')
  @ApiOperation({ summary: 'Block a user and remove any existing friendship or pending request' })
  async block(
    @CurrentUser() user: AuthenticatedUser,
    @Param('userId', ParseUUIDPipe) targetUserId: string,
  ) {
    const data = await this.friendsService.blockUser(user.id, targetUserId);
    return { success: true, data, message: 'User blocked' };
  }

  @Delete('block/:userId')
  @ApiOperation({ summary: 'Unblock a previously blocked user' })
  async unblock(
    @CurrentUser() user: AuthenticatedUser,
    @Param('userId', ParseUUIDPipe) targetUserId: string,
  ) {
    const data = await this.friendsService.unblockUser(user.id, targetUserId);
    return { success: true, data, message: 'User unblocked' };
  }

  @Delete(':friendUserId')
  @ApiOperation({ summary: 'Remove an existing friend' })
  async remove(
    @CurrentUser() user: AuthenticatedUser,
    @Param('friendUserId', ParseUUIDPipe) friendUserId: string,
  ) {
    const data = await this.friendsService.removeFriend(user.id, friendUserId);
    return { success: true, data, message: 'Friend removed' };
  }
}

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
  UseGuards,
} from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import { NonGuestGuard } from '../common/guards/non-guest.guard';
import { SendFriendRequestDto } from './dto/friends.dto';
import { FriendsService } from './friends.service';

@ApiTags('Friends')
@ApiBearerAuth()
@UseGuards(NonGuestGuard)
@Controller('friends')
export class FriendsController {
  constructor(private readonly friendsService: FriendsService) {}

  @Get()
  @ApiOperation({ summary: 'List accepted friends' })
  async listFriends(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.friendsService.listFriends(user.id);
    return { success: true, data };
  }

  @Get('requests/pending')
  @ApiOperation({ summary: 'List incoming and outgoing pending friend requests' })
  async listPending(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.friendsService.listPendingRequests(user.id);
    return { success: true, data };
  }

  @Post('requests')
  @ApiOperation({ summary: 'Send a friend request by user_id or friend_code' })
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

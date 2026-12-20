import {
  Body,
  Controller,
  Delete,
  Get,
  HttpCode,
  HttpStatus,
  Param,
  ParseUUIDPipe,
  Patch,
  Post,
  Query,
} from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import { Throttle } from '@nestjs/throttler';
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import { ChatService } from './chat.service';
import {
  AddGroupMembersDto,
  CreateDirectConversationDto,
  CreateGroupConversationDto,
  SendMessageDto,
  UpdateGroupDto,
  UpdateMemberRoleDto,
} from './dto/chat.dto';

@ApiTags('Chat & Groups')
@ApiBearerAuth()
@Controller('chat')
export class ChatController {
  constructor(private readonly chatService: ChatService) {}

  @Get('users/search')
  @ApiOperation({ summary: 'Search registered users to start private chats or add to groups' })
  async searchUsers(
    @CurrentUser() user: AuthenticatedUser,
    @Query('q') query = '',
  ) {
    const data = await this.chatService.searchUsers(user.id, query);
    return { success: true, data };
  }

  @Get('conversations')
  @ApiOperation({ summary: 'List all private and group conversations with unread counts' })
  async listConversations(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.chatService.listConversations(user.id);
    return { success: true, data };
  }

  @Post('conversations/direct')
  @ApiOperation({ summary: 'Create or open a private 1:1 conversation' })
  async createDirect(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: CreateDirectConversationDto,
  ) {
    const data = await this.chatService.createOrGetDirectConversation(user.id, dto);
    return { success: true, data };
  }

  @Post('groups')
  @ApiOperation({ summary: 'Create a group conversation' })
  async createGroup(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: CreateGroupConversationDto,
  ) {
    const data = await this.chatService.createGroup(user.id, dto);
    return { success: true, data, message: 'Group created' };
  }

  @Get('conversations/:conversationId')
  @ApiOperation({ summary: 'Get conversation details and members' })
  async getConversation(
    @CurrentUser() user: AuthenticatedUser,
    @Param('conversationId', ParseUUIDPipe) conversationId: string,
  ) {
    const data = await this.chatService.getConversation(user.id, conversationId);
    return { success: true, data };
  }

  @Patch('groups/:conversationId')
  @ApiOperation({ summary: 'Edit group title, description, or avatar (admin/owner only)' })
  async updateGroup(
    @CurrentUser() user: AuthenticatedUser,
    @Param('conversationId', ParseUUIDPipe) conversationId: string,
    @Body() dto: UpdateGroupDto,
  ) {
    const data = await this.chatService.updateGroup(user.id, conversationId, dto);
    return { success: true, data, message: 'Group updated' };
  }

  @Post('groups/:conversationId/members')
  @ApiOperation({ summary: 'Add members to a group (admin/owner only)' })
  async addMembers(
    @CurrentUser() user: AuthenticatedUser,
    @Param('conversationId', ParseUUIDPipe) conversationId: string,
    @Body() dto: AddGroupMembersDto,
  ) {
    const data = await this.chatService.addGroupMembers(user.id, conversationId, dto);
    return { success: true, data, message: 'Members added' };
  }

  @Patch('groups/:conversationId/members/:targetUserId/role')
  @ApiOperation({ summary: 'Promote or demote a group member (owner only)' })
  async updateRole(
    @CurrentUser() user: AuthenticatedUser,
    @Param('conversationId', ParseUUIDPipe) conversationId: string,
    @Param('targetUserId', ParseUUIDPipe) targetUserId: string,
    @Body() dto: UpdateMemberRoleDto,
  ) {
    const data = await this.chatService.updateMemberRole(
      user.id,
      conversationId,
      targetUserId,
      dto,
    );
    return { success: true, data };
  }

  @Delete('groups/:conversationId/members/:targetUserId')
  @ApiOperation({ summary: 'Remove a member or leave a group' })
  async removeMember(
    @CurrentUser() user: AuthenticatedUser,
    @Param('conversationId', ParseUUIDPipe) conversationId: string,
    @Param('targetUserId', ParseUUIDPipe) targetUserId: string,
  ) {
    const data = await this.chatService.removeMember(
      user.id,
      conversationId,
      targetUserId,
    );
    return { success: true, data };
  }

  @Get('conversations/:conversationId/messages')
  @ApiOperation({ summary: 'Get paginated messages for a conversation' })
  async getMessages(
    @CurrentUser() user: AuthenticatedUser,
    @Param('conversationId', ParseUUIDPipe) conversationId: string,
    @Query('limit') limit = '40',
    @Query('before') before?: string,
  ) {
    const data = await this.chatService.getMessages(
      user.id,
      conversationId,
      Number(limit) || 40,
      before,
    );
    return { success: true, data };
  }

  @Throttle({ default: { limit: 60, ttl: 60_000 } })
  @Post('conversations/:conversationId/messages')
  @ApiOperation({ summary: 'Send a message to a private or group conversation' })
  async sendMessage(
    @CurrentUser() user: AuthenticatedUser,
    @Param('conversationId', ParseUUIDPipe) conversationId: string,
    @Body() dto: SendMessageDto,
  ) {
    const data = await this.chatService.sendMessage(user.id, conversationId, dto);
    return { success: true, data };
  }

  @HttpCode(HttpStatus.OK)
  @Post('conversations/:conversationId/read')
  @ApiOperation({ summary: 'Mark all messages in a conversation as read' })
  async markRead(
    @CurrentUser() user: AuthenticatedUser,
    @Param('conversationId', ParseUUIDPipe) conversationId: string,
  ) {
    const data = await this.chatService.markConversationRead(user.id, conversationId);
    return { success: true, data };
  }
}

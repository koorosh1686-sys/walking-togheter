import {
  Controller,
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
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import { PaginationQueryDto } from '../common/dto/pagination.dto';
import { ListNotificationsQueryDto } from './dto/notifications.dto';
import { NotificationsService } from './notifications.service';

@ApiTags('Notifications')
@ApiBearerAuth()
@Controller('notifications')
export class NotificationsController {
  constructor(private readonly notificationsService: NotificationsService) {}

  @Get()
  @ApiOperation({ summary: 'List paginated user notifications and unread count' })
  async listNotifications(
    @CurrentUser() user: AuthenticatedUser,
    @Query() query: ListNotificationsQueryDto,
  ) {
    const unreadOnly = query.unread_only === 'true';
    const data = await this.notificationsService.listNotifications(
      user.id,
      query.page ?? 1,
      query.limit ?? 30,
      unreadOnly,
    );
    return { success: true, data };
  }

  @Get('unread')
  @ApiOperation({ summary: 'Retrieve unread and missed notifications from PostgreSQL' })
  async listUnreadNotifications(
    @CurrentUser() user: AuthenticatedUser,
    @Query() query: PaginationQueryDto,
  ) {
    const data = await this.notificationsService.listUnreadNotifications(
      user.id,
      query.limit ?? 50,
    );
    return { success: true, data };
  }

  @Patch(':id/read')
  @ApiOperation({ summary: 'Mark a notification as read' })
  async markRead(
    @CurrentUser() user: AuthenticatedUser,
    @Param('id', ParseUUIDPipe) id: string,
  ) {
    const data = await this.notificationsService.markRead(user.id, id);
    return { success: true, data };
  }

  @HttpCode(HttpStatus.OK)
  @Post('read-all')
  @ApiOperation({ summary: 'Mark all unread notifications as read' })
  async markAllRead(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.notificationsService.markAllRead(user.id);
    return { success: true, data };
  }
}

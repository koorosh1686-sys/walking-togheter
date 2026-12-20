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
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import { PaginationQueryDto } from '../common/dto/pagination.dto';
import { RegisterDeviceTokenDto } from './dto/notifications.dto';
import { NotificationsService } from './notifications.service';

@ApiTags('Notifications')
@ApiBearerAuth()
@Controller()
export class NotificationsController {
  constructor(private readonly notificationsService: NotificationsService) {}

  @Post('devices/register')
  @ApiOperation({ summary: 'Register or refresh an Android/iOS/Web FCM device token' })
  async registerDevice(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: RegisterDeviceTokenDto,
  ) {
    const data = await this.notificationsService.registerDevice(user.id, dto);
    return { success: true, data, message: 'Device token registered' };
  }

  @HttpCode(HttpStatus.OK)
  @Delete('devices/:token')
  @ApiOperation({ summary: 'Remove an FCM device token on logout or refresh' })
  async unregisterDevice(
    @CurrentUser() user: AuthenticatedUser,
    @Param('token') token: string,
  ) {
    const data = await this.notificationsService.unregisterDevice(user.id, token);
    return { success: true, data, message: 'Device token removed' };
  }

  @Get('notifications')
  @ApiOperation({ summary: 'List paginated user notifications and unread count' })
  async listNotifications(
    @CurrentUser() user: AuthenticatedUser,
    @Query() query: PaginationQueryDto,
  ) {
    const data = await this.notificationsService.listNotifications(
      user.id,
      query.page ?? 1,
      query.limit ?? 30,
    );
    return { success: true, data };
  }

  @Patch('notifications/:id/read')
  @ApiOperation({ summary: 'Mark a notification as read' })
  async markRead(
    @CurrentUser() user: AuthenticatedUser,
    @Param('id', ParseUUIDPipe) id: string,
  ) {
    const data = await this.notificationsService.markRead(user.id, id);
    return { success: true, data };
  }
}

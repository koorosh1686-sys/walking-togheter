import {
  ArrayMinSize,
  IsArray,
  IsEnum,
  IsNotEmpty,
  IsOptional,
  IsString,
  IsUUID,
  MaxLength,
  MinLength,
} from 'class-validator';
import { ConversationRole, MessageType } from '@prisma/client';

export class CreateDirectConversationDto {
  @IsUUID()
  target_user_id!: string;
}

export class CreateGroupConversationDto {
  @IsString()
  @MinLength(2)
  @MaxLength(120)
  title!: string;

  @IsOptional()
  @IsString()
  @MaxLength(400)
  description?: string;

  @IsOptional()
  @IsString()
  @MaxLength(512)
  avatar_url?: string;

  @IsArray()
  @ArrayMinSize(1)
  @IsUUID('4', { each: true })
  member_ids!: string[];
}

export class UpdateGroupDto {
  @IsOptional()
  @IsString()
  @MinLength(2)
  @MaxLength(120)
  title?: string;

  @IsOptional()
  @IsString()
  @MaxLength(400)
  description?: string;

  @IsOptional()
  @IsString()
  @MaxLength(512)
  avatar_url?: string;
}

export class AddGroupMembersDto {
  @IsArray()
  @ArrayMinSize(1)
  @IsUUID('4', { each: true })
  member_ids!: string[];
}

export class UpdateMemberRoleDto {
  @IsEnum(ConversationRole)
  role!: ConversationRole;
}

export class SendMessageDto {
  @IsString()
  @IsNotEmpty()
  @MaxLength(4000)
  body!: string;

  @IsOptional()
  @IsEnum(MessageType)
  type?: MessageType;

  @IsOptional()
  @IsString()
  @MaxLength(128)
  client_msg_id?: string;
}

export class MarkReadDto {
  @IsOptional()
  @IsUUID()
  last_message_id?: string;
}

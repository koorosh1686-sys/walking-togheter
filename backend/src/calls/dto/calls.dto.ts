import { IsEnum, IsOptional, IsUUID } from 'class-validator';
import { CallType } from '@prisma/client';

export class StartCallDto {
  @IsUUID()
  conversation_id!: string;

  @IsEnum(CallType)
  type!: CallType;
}

export class CallActionDto {
  @IsOptional()
  reason?: string;
}

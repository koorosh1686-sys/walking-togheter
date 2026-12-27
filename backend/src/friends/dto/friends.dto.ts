import { ApiPropertyOptional } from '@nestjs/swagger';
import { IsOptional, IsString, IsUUID, MaxLength } from 'class-validator';

export class SendFriendRequestDto {
  @ApiPropertyOptional({
    description: 'Target user UUID (provide user_id, friend_code, or username)',
    example: '11111111-1111-4111-8111-111111111101',
  })
  @IsOptional()
  @IsUUID()
  user_id?: string;

  @ApiPropertyOptional({
    description: 'Target user unique friend code',
    example: 'WT-DAN01',
  })
  @IsOptional()
  @IsString()
  @MaxLength(16)
  friend_code?: string;

  @ApiPropertyOptional({
    description: 'Target user unique username (with or without leading @)',
    example: 'alex_runner',
  })
  @IsOptional()
  @IsString()
  @MaxLength(40)
  username?: string;
}

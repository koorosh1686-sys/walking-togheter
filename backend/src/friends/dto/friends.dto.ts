import { ApiPropertyOptional } from '@nestjs/swagger';
import { IsOptional, IsString, IsUUID, MaxLength } from 'class-validator';

export class SendFriendRequestDto {
  @ApiPropertyOptional({
    description: 'Target user UUID (provide either user_id or friend_code)',
    example: '11111111-1111-4111-8111-111111111101',
  })
  @IsOptional()
  @IsUUID()
  user_id?: string;

  @ApiPropertyOptional({
    description: 'Target user unique friend code (provide either user_id or friend_code)',
    example: 'WT-DAN01',
  })
  @IsOptional()
  @IsString()
  @MaxLength(16)
  friend_code?: string;
}

import { ApiPropertyOptional } from '@nestjs/swagger';
import {
  IsNumber,
  IsOptional,
  IsString,
  IsUrl,
  Max,
  MaxLength,
  Min,
  MinLength,
} from 'class-validator';

export class UpdateProfileDto {
  @ApiPropertyOptional({ example: 'Alex Morgan' })
  @IsOptional()
  @IsString()
  @MinLength(2)
  @MaxLength(80)
  display_name?: string;

  @ApiPropertyOptional({ example: 'https://cdn.walkingtogether.app/avatars/alex.jpg' })
  @IsOptional()
  @IsUrl({ protocols: ['http', 'https'], require_protocol: true })
  @MaxLength(512)
  avatar_url?: string;

  @ApiPropertyOptional({ example: 70, minimum: 30, maximum: 250 })
  @IsOptional()
  @IsNumber()
  @Min(30)
  @Max(250)
  weight_kg?: number;

  @ApiPropertyOptional({ example: 5, minimum: 1, maximum: 50 })
  @IsOptional()
  @IsNumber()
  @Min(1)
  @Max(50)
  daily_goal_km?: number;

  @ApiPropertyOptional({ example: 'Morning runner preparing for a 10K.' })
  @IsOptional()
  @IsString()
  @MaxLength(300)
  bio?: string;
}

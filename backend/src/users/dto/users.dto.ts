import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';
import {
  IsBoolean,
  IsIn,
  IsNumber,
  IsOptional,
  IsString,
  Matches,
  Max,
  MaxLength,
  Min,
  MinLength,
} from 'class-validator';
import { SUPPORTED_LOCALES } from '../../i18n/locales';

export class UpdateProfileDto {
  @ApiPropertyOptional({ example: 'Alex Morgan' })
  @IsOptional()
  @IsString()
  @MinLength(2)
  @MaxLength(80)
  display_name?: string;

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

  @ApiPropertyOptional({ example: 'fa', enum: SUPPORTED_LOCALES })
  @IsOptional()
  @IsString()
  @IsIn(SUPPORTED_LOCALES)
  preferred_locale?: string;

  @ApiPropertyOptional({ example: 'alex_runner' })
  @IsOptional()
  @IsString()
  @Matches(/^[a-zA-Z0-9._]{3,30}$/, {
    message: 'Username must be 3-30 characters using letters, numbers, dots, or underscores.',
  })
  username?: string;

  @ApiPropertyOptional({ example: true })
  @IsOptional()
  @IsBoolean()
  show_online_status?: boolean;

  @ApiPropertyOptional({ example: true })
  @IsOptional()
  @IsBoolean()
  show_last_seen?: boolean;
}

export class UpdateLocaleDto {
  @ApiProperty({ example: 'fa', enum: SUPPORTED_LOCALES })
  @IsString()
  @IsIn(SUPPORTED_LOCALES)
  preferred_locale!: string;
}

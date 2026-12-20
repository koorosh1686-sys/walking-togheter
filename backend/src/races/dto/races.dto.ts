import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';
import { RaceType } from '@prisma/client';
import {
  IsBoolean,
  IsEnum,
  IsInt,
  IsLatitude,
  IsLongitude,
  IsNumber,
  IsOptional,
  IsString,
  IsUUID,
  Max,
  MaxLength,
  Min,
} from 'class-validator';

export const ALLOWED_SPRINT_DURATIONS = [5, 10, 15, 30, 45, 60] as const;
export const ENDURANCE_DURATION_MINUTES = 1440; // 24 hours

export class CreateRaceDto {
  @ApiProperty({ enum: RaceType, example: RaceType.sprint })
  @IsEnum(RaceType)
  type: RaceType;

  @ApiPropertyOptional({
    description:
      'Required for sprint (5, 10, 15, 30, 45, 60). Forced to 1440 for endurance. Optional for solo/friendly.',
    example: 15,
  })
  @IsOptional()
  @IsInt()
  @Min(0)
  @Max(1440)
  duration_minutes?: number;

  @ApiPropertyOptional({
    description: 'Optional opponent UUID to invite directly',
    example: '11111111-1111-4111-8111-111111111102',
  })
  @IsOptional()
  @IsUUID()
  opponent_id?: string;

  @ApiPropertyOptional({ default: true })
  @IsOptional()
  @IsBoolean()
  is_public?: boolean;

  @ApiPropertyOptional({
    description: 'Generate a short shareable invite code',
    default: true,
  })
  @IsOptional()
  @IsBoolean()
  generate_invite_code?: boolean;
}

export class JoinByCodeDto {
  @ApiProperty({ example: 'WT-DEMO24' })
  @IsString()
  @MaxLength(16)
  invite_code: string;
}

export class ProgressUpdateDto {
  @ApiProperty({
    description: 'Unix timestamp (seconds or milliseconds UTC)',
    example: 1734567890,
  })
  @IsNumber()
  @Min(1)
  timestamp: number;

  @ApiProperty({ example: 35.6892 })
  @IsLatitude()
  latitude: number;

  @ApiProperty({ example: 51.389 })
  @IsLongitude()
  longitude: number;

  @ApiProperty({ example: 12.5, minimum: 0 })
  @IsNumber()
  @Min(0)
  @Max(5000)
  accuracy: number;

  @ApiProperty({ example: 1450.3, minimum: 0 })
  @IsNumber()
  @Min(0)
  @Max(300_000)
  distance_meters: number;

  @ApiProperty({ example: 1870, minimum: 0 })
  @IsInt()
  @Min(0)
  @Max(500_000)
  steps: number;

  @ApiProperty({ example: 92, minimum: 0 })
  @IsNumber()
  @Min(0)
  @Max(50_000)
  calories: number;

  @ApiProperty({ example: 9.4, minimum: 0 })
  @IsNumber()
  @Min(0)
  @Max(300)
  speed_kmh: number;

  @ApiProperty({ example: 11.2, minimum: 0 })
  @IsNumber()
  @Min(0)
  @Max(200)
  acceleration_magnitude: number;

  @ApiPropertyOptional({
    description: 'Optional estimated dominant accelerometer frequency in Hz',
    example: 2.1,
  })
  @IsOptional()
  @IsNumber()
  @Min(0)
  @Max(50)
  accelerometer_freq_hz?: number;

  @ApiProperty({ example: false })
  @IsBoolean()
  mock_location: boolean;

  @ApiPropertyOptional({ example: 'gps' })
  @IsOptional()
  @IsString()
  @MaxLength(32)
  provider?: string;

  @ApiPropertyOptional({
    description: 'Temporary local suspicion score computed by Android client',
    example: 0,
  })
  @IsOptional()
  @IsInt()
  @Min(0)
  @Max(1000)
  client_suspicion_score?: number;
}

export class SubmitFinalResultDto extends ProgressUpdateDto {}

export class SyncCompletedRaceDto {
  @ApiProperty({ example: 'android-race-1734567890-42' })
  @IsString()
  @MaxLength(128)
  client_race_key!: string;

  @ApiProperty({ enum: RaceType, example: RaceType.solo })
  @IsEnum(RaceType)
  type!: RaceType;

  @ApiProperty({ example: 15, minimum: 0, maximum: 1440 })
  @IsInt()
  @Min(0)
  @Max(1440)
  duration_minutes!: number;

  @ApiProperty({ example: 900, minimum: 1 })
  @IsInt()
  @Min(1)
  @Max(172_800)
  elapsed_seconds!: number;

  @ApiProperty({ example: 2150.4, minimum: 0 })
  @IsNumber()
  @Min(0)
  @Max(300_000)
  distance_meters!: number;

  @ApiProperty({ example: 2840, minimum: 0 })
  @IsInt()
  @Min(0)
  @Max(500_000)
  steps!: number;

  @ApiProperty({ example: 148.5, minimum: 0 })
  @IsNumber()
  @Min(0)
  @Max(50_000)
  calories!: number;

  @ApiProperty({ example: 1734567890000 })
  @IsNumber()
  @Min(1)
  completed_at_ms!: number;

  @ApiPropertyOptional({ example: 0 })
  @IsOptional()
  @IsInt()
  @Min(0)
  @Max(1000)
  client_suspicion_score?: number;

  @ApiPropertyOptional({ example: false })
  @IsOptional()
  @IsBoolean()
  did_win?: boolean;
}

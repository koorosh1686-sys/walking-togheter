import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';
import { RaceRoomVisibility, RaceType } from '@prisma/client';
import { Type } from 'class-transformer';
import {
  ArrayMaxSize,
  ArrayMinSize,
  IsArray,
  IsBoolean,
  IsDateString,
  IsEnum,
  IsInt,
  IsNumber,
  IsOptional,
  IsString,
  IsUUID,
  Max,
  MaxLength,
  Min,
  MinLength,
  ValidateNested,
} from 'class-validator';

export class CreateRaceRoomDto {
  @ApiProperty({ example: 'Morning 15-min Sprint' })
  @IsString()
  @MinLength(2)
  @MaxLength(100)
  room_name!: string;

  @ApiPropertyOptional({ enum: RaceType, default: RaceType.sprint })
  @IsOptional()
  @IsEnum(RaceType)
  race_type?: RaceType;

  @ApiPropertyOptional({ minimum: 5, maximum: 1440, default: 15 })
  @IsOptional()
  @IsInt()
  @Min(5)
  @Max(1440)
  duration_minutes?: number;

  @ApiProperty({ minimum: 2, maximum: 4, example: 3 })
  @IsInt()
  @Min(2)
  @Max(4)
  capacity!: number;

  @ApiPropertyOptional({ enum: RaceRoomVisibility, default: RaceRoomVisibility.PUBLIC })
  @IsOptional()
  @IsEnum(RaceRoomVisibility)
  visibility?: RaceRoomVisibility;

  @ApiPropertyOptional({ default: false })
  @IsOptional()
  @IsBoolean()
  invite_only?: boolean;
}

export class JoinRoomByCodeDto {
  @ApiProperty({ example: 'RM-AB12CD' })
  @IsString()
  @MinLength(4)
  @MaxLength(16)
  invite_code!: string;
}

export class SetRoomReadyDto {
  @ApiProperty({ example: true })
  @IsBoolean()
  is_ready!: boolean;
}

export class CreateRoomInvitationsDto {
  @ApiProperty({ type: [String] })
  @IsArray()
  @ArrayMinSize(1)
  @ArrayMaxSize(10)
  @IsUUID('4', { each: true })
  invitee_ids!: string[];

  @ApiPropertyOptional({ maxLength: 200 })
  @IsOptional()
  @IsString()
  @MaxLength(200)
  message?: string;
}

export class RaceRoomSampleDto {
  @ApiProperty({ example: 0 })
  @IsInt()
  @Min(0)
  sequence!: number;

  @ApiPropertyOptional({ example: 'f47ac10b-58cc-4372-a567-0e02b2c3d479' })
  @IsOptional()
  @IsString()
  @MaxLength(64)
  client_sample_id?: string;

  @ApiProperty({ example: '2026-12-27T12:00:00.000Z' })
  @IsDateString()
  recorded_at!: string;

  @ApiProperty()
  @IsNumber()
  @Min(-90)
  @Max(90)
  latitude!: number;

  @ApiProperty()
  @IsNumber()
  @Min(-180)
  @Max(180)
  longitude!: number;

  @ApiProperty()
  @IsNumber()
  @Min(0)
  @Max(5000)
  accuracy!: number;

  @ApiProperty()
  @IsNumber()
  @Min(0)
  @Max(300_000)
  distance_meters!: number;

  @ApiProperty()
  @IsInt()
  @Min(0)
  @Max(500_000)
  steps!: number;

  @ApiProperty()
  @IsNumber()
  @Min(0)
  @Max(50_000)
  calories!: number;

  @ApiProperty()
  @IsNumber()
  @Min(0)
  @Max(300)
  speed_kmh!: number;

  @ApiProperty()
  @IsNumber()
  @Min(0)
  @Max(200)
  acceleration_magnitude!: number;

  @ApiPropertyOptional()
  @IsOptional()
  @IsNumber()
  @Min(0)
  @Max(50)
  accelerometer_freq_hz?: number;

  @ApiPropertyOptional()
  @IsOptional()
  @IsNumber()
  @Min(0)
  @Max(100)
  gyro_magnitude?: number;

  @ApiPropertyOptional()
  @IsOptional()
  @IsString()
  @MaxLength(32)
  activity_type?: string;

  @ApiPropertyOptional()
  @IsOptional()
  @IsBoolean()
  has_step_sensor?: boolean;

  @ApiPropertyOptional()
  @IsOptional()
  @IsBoolean()
  has_gyro_sensor?: boolean;

  @ApiPropertyOptional()
  @IsOptional()
  @IsBoolean()
  mock_location?: boolean;

  @ApiPropertyOptional({ default: 'gps' })
  @IsOptional()
  @IsString()
  @MaxLength(32)
  provider?: string;

  @ApiPropertyOptional()
  @IsOptional()
  @IsInt()
  @Min(0)
  @Max(1000)
  client_suspicion_score?: number;

  @ApiPropertyOptional()
  @IsOptional()
  @IsBoolean()
  is_final?: boolean;
}

export class SubmitRoomSamplesDto {
  @ApiProperty({ type: [RaceRoomSampleDto] })
  @IsArray()
  @ArrayMinSize(1)
  @ArrayMaxSize(30)
  @ValidateNested({ each: true })
  @Type(() => RaceRoomSampleDto)
  samples!: RaceRoomSampleDto[];
}

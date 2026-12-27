import { ApiProperty, ApiPropertyOptional } from '@nestjs/swagger';
import {
  IsEmail,
  IsNumber,
  IsOptional,
  IsString,
  Length,
  Matches,
  Max,
  MaxLength,
  Min,
  MinLength,
} from 'class-validator';

export class RegisterDto {
  @ApiProperty({ example: 'alex@walkingtogether.app' })
  @IsEmail()
  @MaxLength(255)
  email: string;

  @ApiProperty({ minLength: 8, maxLength: 72, example: 'StrongPass123!' })
  @IsString()
  @MinLength(8)
  @MaxLength(72)
  password: string;

  @ApiProperty({ example: 'Alex Morgan' })
  @IsString()
  @MinLength(2)
  @MaxLength(80)
  display_name: string;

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
}

export class LoginDto {
  @ApiProperty({ example: 'alex@walkingtogether.app' })
  @IsEmail()
  @MaxLength(255)
  email: string;

  @ApiProperty({ example: 'StrongPass123!' })
  @IsString()
  @MinLength(1)
  @MaxLength(72)
  password: string;
}

export class GuestLoginDto {
  @ApiPropertyOptional({ example: 'Guest Runner' })
  @IsOptional()
  @IsString()
  @MinLength(2)
  @MaxLength(80)
  display_name?: string;
}

export class RefreshTokenDto {
  @ApiProperty({ description: 'Valid JWT refresh token' })
  @IsString()
  @MinLength(20)
  refresh_token: string;
}

export class PasswordResetRequestDto {
  @ApiProperty({ example: 'alex@walkingtogether.app' })
  @IsEmail()
  @MaxLength(255)
  email: string;
}

export class PasswordResetConfirmDto {
  @ApiProperty({ example: 'alex@walkingtogether.app' })
  @IsEmail()
  @MaxLength(255)
  email: string;

  @ApiProperty({ example: '482910', description: '6-digit verification code' })
  @IsString()
  @Length(6, 6)
  @Matches(/^\d{6}$/, { message: 'code must be a 6-digit numeric code' })
  code: string;

  @ApiProperty({ minLength: 8, maxLength: 72, example: 'NewStrongPass123!' })
  @IsString()
  @MinLength(8)
  @MaxLength(72)
  new_password: string;
}

export class EmailVerificationConfirmDto {
  @ApiProperty({ example: '482910', description: '6-digit verification code' })
  @IsString()
  @Length(6, 6)
  @Matches(/^\d{6}$/, { message: 'code must be a 6-digit numeric code' })
  code: string;
}

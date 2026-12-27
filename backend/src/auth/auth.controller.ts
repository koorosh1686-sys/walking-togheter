import { Body, Controller, HttpCode, HttpStatus, Post } from '@nestjs/common';
import { ApiBearerAuth, ApiOperation, ApiTags } from '@nestjs/swagger';
import { Throttle } from '@nestjs/throttler';
import {
  AuthenticatedUser,
  CurrentUser,
} from '../common/decorators/current-user.decorator';
import { Public } from '../common/decorators/public.decorator';
import { AuthService } from './auth.service';
import {
  EmailVerificationConfirmDto,
  GuestLoginDto,
  LoginDto,
  PasswordResetConfirmDto,
  PasswordResetRequestDto,
  RefreshTokenDto,
  RegisterDto,
} from './dto/auth.dto';

@ApiTags('Auth')
@Controller('auth')
export class AuthController {
  constructor(private readonly authService: AuthService) {}

  @Public()
  @Throttle({ default: { limit: 10, ttl: 60_000 } })
  @Post('register')
  @ApiOperation({ summary: 'Register a new user with email and password' })
  async register(@Body() dto: RegisterDto) {
    const data = await this.authService.register(dto);
    return { success: true, data, message: 'Account created successfully' };
  }

  @Public()
  @Throttle({ default: { limit: 10, ttl: 60_000 } })
  @HttpCode(HttpStatus.OK)
  @Post('login')
  @ApiOperation({ summary: 'Sign in with email and password' })
  async login(@Body() dto: LoginDto) {
    const data = await this.authService.login(dto);
    return { success: true, data, message: 'Signed in successfully' };
  }

  @Public()
  @Throttle({ default: { limit: 10, ttl: 60_000 } })
  @HttpCode(HttpStatus.OK)
  @Post('guest')
  @ApiOperation({ summary: 'Start a limited Guest Mode session' })
  async guest(@Body() dto: GuestLoginDto) {
    const data = await this.authService.loginGuest(dto);
    return { success: true, data, message: 'Guest session started' };
  }

  @Public()
  @Throttle({ default: { limit: 20, ttl: 60_000 } })
  @HttpCode(HttpStatus.OK)
  @Post('refresh')
  @ApiOperation({ summary: 'Rotate access and refresh tokens' })
  async refresh(@Body() dto: RefreshTokenDto) {
    const data = await this.authService.refreshTokens(dto.refresh_token);
    return { success: true, data, message: 'Tokens refreshed' };
  }

  @ApiBearerAuth()
  @HttpCode(HttpStatus.OK)
  @Post('logout')
  @ApiOperation({ summary: 'Revoke refresh and access tokens and log out' })
  async logout(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.authService.logout(user.id);
    return { success: true, data, message: 'Logged out successfully' };
  }

  @Public()
  @Throttle({ default: { limit: 5, ttl: 60_000 } })
  @HttpCode(HttpStatus.OK)
  @Post('password-reset/request')
  @ApiOperation({ summary: 'Request a backend password reset verification code' })
  async requestPasswordReset(@Body() dto: PasswordResetRequestDto) {
    const data = await this.authService.requestPasswordReset(dto.email);
    return {
      success: true,
      data,
      message: 'If an account exists for this email, a reset code has been issued.',
    };
  }

  @Public()
  @Throttle({ default: { limit: 10, ttl: 60_000 } })
  @HttpCode(HttpStatus.OK)
  @Post('password-reset/confirm')
  @ApiOperation({ summary: 'Confirm a password reset with verification code and new password' })
  async confirmPasswordReset(@Body() dto: PasswordResetConfirmDto) {
    const data = await this.authService.confirmPasswordReset(dto);
    return {
      success: true,
      data,
      message: 'Password updated. Please sign in with your new password.',
    };
  }

  @ApiBearerAuth()
  @Throttle({ default: { limit: 5, ttl: 60_000 } })
  @HttpCode(HttpStatus.OK)
  @Post('email-verification/request')
  @ApiOperation({ summary: 'Issue a new email verification code for the signed-in user' })
  async requestEmailVerification(@CurrentUser() user: AuthenticatedUser) {
    const data = await this.authService.requestEmailVerification(user.id);
    return {
      success: true,
      data,
      message: data.email_verified
        ? 'Email is already verified.'
        : 'Verification code issued.',
    };
  }

  @ApiBearerAuth()
  @Throttle({ default: { limit: 10, ttl: 60_000 } })
  @HttpCode(HttpStatus.OK)
  @Post('email-verification/confirm')
  @ApiOperation({ summary: 'Verify the signed-in user email with a 6-digit code' })
  async confirmEmailVerification(
    @CurrentUser() user: AuthenticatedUser,
    @Body() dto: EmailVerificationConfirmDto,
  ) {
    const data = await this.authService.confirmEmailVerification(user.id, dto.code);
    return {
      success: true,
      data,
      message: 'Email address verified successfully.',
    };
  }
}

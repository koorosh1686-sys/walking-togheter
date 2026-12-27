import {
  BadRequestException,
  ConflictException,
  Injectable,
  Logger,
  UnauthorizedException,
} from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { JwtService } from '@nestjs/jwt';
import { Prisma } from '@prisma/client';
import * as bcrypt from 'bcrypt';
import * as crypto from 'crypto';
import {
  generateShortCode,
  hashToken,
  timingSafeTokenMatch,
} from '../common/utils/code-generator.util';
import { PrismaService } from '../prisma/prisma.service';
import { UsersService } from '../users/users.service';
import {
  GuestLoginDto,
  LoginDto,
  PasswordResetConfirmDto,
  RegisterDto,
} from './dto/auth.dto';

interface JwtRefreshPayload {
  sub: string;
  type: 'refresh';
  tv?: number;
}

const VERIFICATION_CODE_TTL_MS = 15 * 60 * 1000;

@Injectable()
export class AuthService {
  private readonly logger = new Logger(AuthService.name);
  private readonly bcryptRounds = 12;

  constructor(
    private readonly prisma: PrismaService,
    private readonly jwtService: JwtService,
    private readonly configService: ConfigService,
    private readonly usersService: UsersService,
  ) {}

  async register(dto: RegisterDto) {
    const normalizedEmail = dto.email.trim().toLowerCase();
    const existing = await this.prisma.user.findUnique({
      where: { email: normalizedEmail },
      select: { id: true },
    });
    if (existing) {
      throw new ConflictException('An account with this email already exists.');
    }

    const passwordHash = await bcrypt.hash(dto.password, this.bcryptRounds);
    const friendCode = await this.generateUniqueFriendCode();
    const baseUsername = (dto.display_name || normalizedEmail.split('@')[0] || 'runner')
      .toLowerCase()
      .replace(/[^a-z0-9._]/g, '_')
      .replace(/_+/g, '_')
      .replace(/^_|_$/g, '')
      .slice(0, 20) || 'runner';
    const usernameSuffix = friendCode.replace(/[^a-z0-9]/gi, '').toLowerCase().slice(-4);
    const username = `${baseUsername.length >= 3 ? baseUsername : 'runner'}_${usernameSuffix}`;
    const verificationCode = this.generateVerificationCode();
    const verificationExpiresAt = new Date(Date.now() + VERIFICATION_CODE_TTL_MS);

    let user;
    try {
      user = await this.prisma.user.create({
        data: {
          email: normalizedEmail,
          passwordHash,
          username,
          displayName: dto.display_name.trim(),
          friendCode,
          isGuest: false,
          emailVerified: false,
          emailVerificationTokenHash: hashToken(verificationCode),
          emailVerificationExpiresAt: verificationExpiresAt,
          weightKg: dto.weight_kg ?? 70,
          dailyGoalKm: dto.daily_goal_km ?? 5,
        },
      });
    } catch (err) {
      if (
        err instanceof Prisma.PrismaClientKnownRequestError &&
        err.code === 'P2002'
      ) {
        throw new ConflictException('An account with this email already exists.');
      }
      throw err;
    }

    await this.dispatchEmailCode({
      email: normalizedEmail,
      purpose: 'email_verification',
      code: verificationCode,
      expiresAt: verificationExpiresAt,
    });

    const tokens = await this.issueAndStoreTokens(user);
    return {
      user: this.usersService.formatPublicUser(user, true),
      ...tokens,
    };
  }

  async login(dto: LoginDto) {
    const normalizedEmail = dto.email.trim().toLowerCase();
    const user = await this.prisma.user.findUnique({
      where: { email: normalizedEmail },
    });

    if (!user || !user.passwordHash || user.isGuest) {
      throw new UnauthorizedException('Invalid email or password.');
    }

    const validPassword = await bcrypt.compare(dto.password, user.passwordHash);
    if (!validPassword) {
      throw new UnauthorizedException('Invalid email or password.');
    }

    const tokens = await this.issueAndStoreTokens(user);
    return {
      user: this.usersService.formatPublicUser(user, true),
      ...tokens,
    };
  }

  async loginGuest(dto: GuestLoginDto) {
    const friendCode = await this.generateUniqueFriendCode();
    const user = await this.prisma.user.create({
      data: {
        displayName: dto.display_name?.trim() || 'Guest Runner',
        friendCode,
        isGuest: true,
        weightKg: 70,
        dailyGoalKm: 5,
      },
    });

    const tokens = await this.issueAndStoreTokens(user);
    return {
      user: this.usersService.formatPublicUser(user, true),
      ...tokens,
    };
  }

  async refreshTokens(refreshToken: string) {
    let payload: JwtRefreshPayload;
    try {
      payload = await this.jwtService.verifyAsync<JwtRefreshPayload>(
        refreshToken,
        {
          secret: this.configService.getOrThrow<string>('JWT_REFRESH_SECRET'),
        },
      );
    } catch {
      throw new UnauthorizedException('Invalid or expired refresh token.');
    }

    if (payload.type !== 'refresh' || !payload.sub) {
      throw new UnauthorizedException('Invalid refresh token payload.');
    }

    const user = await this.prisma.user.findUnique({
      where: { id: payload.sub },
    });

    const payloadVersion = typeof payload.tv === 'number' ? payload.tv : 0;
    if (
      !user ||
      !user.refreshTokenHash ||
      payloadVersion !== (user.tokenVersion ?? 0) ||
      !timingSafeTokenMatch(refreshToken, user.refreshTokenHash)
    ) {
      throw new UnauthorizedException('Refresh token has been revoked.');
    }

    const tokens = await this.issueAndStoreTokens(user);
    return {
      user: this.usersService.formatPublicUser(user, true),
      ...tokens,
    };
  }

  async logout(userId: string) {
    await this.prisma.user.update({
      where: { id: userId },
      data: {
        refreshTokenHash: null,
        tokenVersion: { increment: 1 },
      },
    });
    return { logged_out: true };
  }

  async requestPasswordReset(email: string) {
    const normalizedEmail = email.trim().toLowerCase();
    const user = await this.prisma.user.findUnique({
      where: { email: normalizedEmail },
      select: { id: true, email: true, isGuest: true },
    });

    if (user && !user.isGuest && user.email) {
      const code = this.generateVerificationCode();
      const expiresAt = new Date(Date.now() + VERIFICATION_CODE_TTL_MS);

      await this.prisma.user.update({
        where: { id: user.id },
        data: {
          passwordResetTokenHash: hashToken(code),
          passwordResetExpiresAt: expiresAt,
        },
      });

      await this.dispatchEmailCode({
        email: user.email,
        purpose: 'password_reset',
        code,
        expiresAt,
      });
    }

    // Never reveal whether an email address exists in the database.
    return {
      requested: true,
      delivery_configured: Boolean(
        this.configService.get<string>('EMAIL_WEBHOOK_URL')?.trim(),
      ),
    };
  }

  async confirmPasswordReset(dto: PasswordResetConfirmDto) {
    const normalizedEmail = dto.email.trim().toLowerCase();
    const user = await this.prisma.user.findUnique({
      where: { email: normalizedEmail },
      select: {
        id: true,
        isGuest: true,
        passwordResetTokenHash: true,
        passwordResetExpiresAt: true,
      },
    });

    if (
      !user ||
      user.isGuest ||
      !user.passwordResetTokenHash ||
      !user.passwordResetExpiresAt ||
      user.passwordResetExpiresAt.getTime() < Date.now() ||
      !timingSafeTokenMatch(dto.code.trim(), user.passwordResetTokenHash)
    ) {
      throw new BadRequestException('Invalid or expired password reset code.');
    }

    const passwordHash = await bcrypt.hash(dto.new_password, this.bcryptRounds);
    await this.prisma.user.update({
      where: { id: user.id },
      data: {
        passwordHash,
        passwordResetTokenHash: null,
        passwordResetExpiresAt: null,
        refreshTokenHash: null,
        tokenVersion: { increment: 1 },
      },
    });

    return { reset: true };
  }

  async requestEmailVerification(userId: string) {
    const user = await this.prisma.user.findUnique({
      where: { id: userId },
      select: { id: true, email: true, emailVerified: true, isGuest: true },
    });
    if (!user || user.isGuest || !user.email) {
      throw new BadRequestException('No verifiable email address on this account.');
    }
    if (user.emailVerified) {
      return { sent: false, email_verified: true };
    }

    const code = this.generateVerificationCode();
    const expiresAt = new Date(Date.now() + VERIFICATION_CODE_TTL_MS);

    await this.prisma.user.update({
      where: { id: user.id },
      data: {
        emailVerificationTokenHash: hashToken(code),
        emailVerificationExpiresAt: expiresAt,
      },
    });

    await this.dispatchEmailCode({
      email: user.email,
      purpose: 'email_verification',
      code,
      expiresAt,
    });

    return {
      sent: true,
      email_verified: false,
      delivery_configured: Boolean(
        this.configService.get<string>('EMAIL_WEBHOOK_URL')?.trim(),
      ),
    };
  }

  async confirmEmailVerification(userId: string, code: string) {
    const user = await this.prisma.user.findUnique({
      where: { id: userId },
      select: {
        id: true,
        emailVerified: true,
        emailVerificationTokenHash: true,
        emailVerificationExpiresAt: true,
      },
    });
    if (!user) {
      throw new UnauthorizedException('User account no longer exists.');
    }
    if (user.emailVerified) {
      return { email_verified: true };
    }
    if (
      !user.emailVerificationTokenHash ||
      !user.emailVerificationExpiresAt ||
      user.emailVerificationExpiresAt.getTime() < Date.now() ||
      !timingSafeTokenMatch(code.trim(), user.emailVerificationTokenHash)
    ) {
      throw new BadRequestException('Invalid or expired verification code.');
    }

    await this.prisma.user.update({
      where: { id: user.id },
      data: {
        emailVerified: true,
        emailVerificationTokenHash: null,
        emailVerificationExpiresAt: null,
      },
    });

    return { email_verified: true };
  }

  private async issueAndStoreTokens(user: {
    id: string;
    email: string | null;
    displayName: string;
    isGuest: boolean;
    tokenVersion?: number;
  }) {
    const accessSecret = this.configService.getOrThrow<string>('JWT_ACCESS_SECRET');
    const refreshSecret = this.configService.getOrThrow<string>('JWT_REFRESH_SECRET');
    const accessExpiresIn = this.configService.get<string>('JWT_ACCESS_EXPIRES_IN') ?? '15m';
    const refreshExpiresIn = this.configService.get<string>('JWT_REFRESH_EXPIRES_IN') ?? '30d';
    const tv = user.tokenVersion ?? 0;

    const [accessToken, refreshToken] = await Promise.all([
      this.jwtService.signAsync(
        {
          sub: user.id,
          email: user.email,
          displayName: user.displayName,
          isGuest: user.isGuest,
          type: 'access',
          tv,
        },
        { secret: accessSecret, expiresIn: accessExpiresIn },
      ),
      this.jwtService.signAsync(
        { sub: user.id, type: 'refresh', tv },
        { secret: refreshSecret, expiresIn: refreshExpiresIn },
      ),
    ]);

    await this.prisma.user.update({
      where: { id: user.id },
      data: { refreshTokenHash: hashToken(refreshToken) },
    });

    return {
      access_token: accessToken,
      refresh_token: refreshToken,
      token_type: 'Bearer',
      expires_in: accessExpiresIn,
    };
  }

  private generateVerificationCode(): string {
    return String(crypto.randomInt(100000, 1000000));
  }

  private async dispatchEmailCode(params: {
    email: string;
    purpose: 'email_verification' | 'password_reset';
    code: string;
    expiresAt: Date;
  }): Promise<void> {
    const webhookUrl = this.configService.get<string>('EMAIL_WEBHOOK_URL')?.trim();
    if (!webhookUrl) {
      this.logger.warn(
        `EMAIL_WEBHOOK_URL is not configured; skipped outbound ${params.purpose} dispatch.`,
      );
      return;
    }

    try {
      const parsed = new URL(webhookUrl);
      const isProd = this.configService.get<string>('NODE_ENV') === 'production';
      if (parsed.protocol !== 'https:' && (isProd || parsed.protocol !== 'http:')) {
        this.logger.warn('Refusing insecure EMAIL_WEBHOOK_URL protocol.');
        return;
      }

      const secret = this.configService.get<string>('EMAIL_WEBHOOK_SECRET')?.trim();
      const headers: Record<string, string> = {
        'Content-Type': 'application/json',
      };
      if (secret) {
        headers['X-Webhook-Secret'] = secret;
      }

      const resp = await fetch(webhookUrl, {
        method: 'POST',
        headers,
        body: JSON.stringify({
          to: params.email,
          purpose: params.purpose,
          code: params.code,
          expires_at: params.expiresAt.toISOString(),
        }),
        signal: AbortSignal.timeout(5000),
      });
      if (!resp.ok) {
        this.logger.warn(`EMAIL_WEBHOOK_URL responded with HTTP ${resp.status} for ${params.purpose}.`);
      }
    } catch (err) {
      this.logger.warn(`Email webhook dispatch failed for ${params.purpose}: ${(err as Error).message}`);
    }
  }

  private async generateUniqueFriendCode(): Promise<string> {
    for (let attempt = 0; attempt < 8; attempt++) {
      const code = generateShortCode('WT', 6);
      const exists = await this.prisma.user.findUnique({
        where: { friendCode: code },
        select: { id: true },
      });
      if (!exists) return code;
    }
    return generateShortCode('WT', 8);
  }
}

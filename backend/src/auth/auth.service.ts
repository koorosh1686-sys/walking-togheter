import {
  ConflictException,
  Injectable,
  UnauthorizedException,
} from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { JwtService } from '@nestjs/jwt';
import * as bcrypt from 'bcrypt';
import {
  generateShortCode,
  hashToken,
  timingSafeTokenMatch,
} from '../common/utils/code-generator.util';
import { PrismaService } from '../prisma/prisma.service';
import { UsersService } from '../users/users.service';
import { GuestLoginDto, LoginDto, RegisterDto } from './dto/auth.dto';

interface JwtRefreshPayload {
  sub: string;
  type: 'refresh';
}

@Injectable()
export class AuthService {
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

    const user = await this.prisma.user.create({
      data: {
        email: normalizedEmail,
        passwordHash,
        displayName: dto.display_name.trim(),
        friendCode,
        isGuest: false,
        weightKg: dto.weight_kg ?? 70,
        dailyGoalKm: dto.daily_goal_km ?? 5,
      },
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

    if (
      !user ||
      !user.refreshTokenHash ||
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
      data: { refreshTokenHash: null },
    });
    return { logged_out: true };
  }

  private async issueAndStoreTokens(user: {
    id: string;
    email: string | null;
    displayName: string;
    isGuest: boolean;
  }) {
    const accessSecret = this.configService.getOrThrow<string>('JWT_ACCESS_SECRET');
    const refreshSecret = this.configService.getOrThrow<string>('JWT_REFRESH_SECRET');
    const accessExpiresIn = this.configService.get<string>('JWT_ACCESS_EXPIRES_IN') ?? '15m';
    const refreshExpiresIn = this.configService.get<string>('JWT_REFRESH_EXPIRES_IN') ?? '30d';

    const [accessToken, refreshToken] = await Promise.all([
      this.jwtService.signAsync(
        {
          sub: user.id,
          email: user.email,
          displayName: user.displayName,
          isGuest: user.isGuest,
          type: 'access',
        },
        { secret: accessSecret, expiresIn: accessExpiresIn },
      ),
      this.jwtService.signAsync(
        { sub: user.id, type: 'refresh' },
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

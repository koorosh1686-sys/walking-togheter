import {
  BadRequestException,
  ConflictException,
  ExecutionContext,
  ForbiddenException,
  UnauthorizedException,
} from '@nestjs/common';
import { ConfigService } from '@nestjs/config';
import { Reflector } from '@nestjs/core';
import { JwtService } from '@nestjs/jwt';
import { Prisma } from '@prisma/client';
import * as bcrypt from 'bcrypt';
import { GlobalExceptionFilter } from '../common/filters/http-exception.filter';
import { JwtAuthGuard } from '../common/guards/jwt-auth.guard';
import { hashToken } from '../common/utils/code-generator.util';
import { AuthService } from './auth.service';

describe('AuthService & JwtAuthGuard (backend-only)', () => {
  const jwtService = new JwtService({});
  const configValues: Record<string, string> = {
    JWT_ACCESS_SECRET: 'test-access-secret-key-at-least-32-chars-long',
    JWT_REFRESH_SECRET: 'test-refresh-secret-key-at-least-32-chars-long',
    JWT_ACCESS_EXPIRES_IN: '15m',
    JWT_REFRESH_EXPIRES_IN: '30d',
  };
  const configService = {
    getOrThrow: (k: string) => configValues[k],
    get: (k: string) => configValues[k],
  } as unknown as ConfigService;

  const usersService = {
    formatPublicUser: (u: Record<string, unknown>) => ({
      id: u.id,
      email: u.email,
      display_name: u.displayName,
      friend_code: u.friendCode,
      is_guest: u.isGuest,
      email_verified: u.emailVerified,
    }),
  };

  function makePrismaMock() {
    return {
      user: {
        findUnique: jest.fn(),
        create: jest.fn(),
        update: jest.fn(),
      },
    };
  }

  function makeContext(authHeader?: string): {
    ctx: ExecutionContext;
    req: { headers: Record<string, string>; user?: Record<string, unknown> };
  } {
    const req: { headers: Record<string, string>; user?: Record<string, unknown> } = {
      headers: authHeader ? { authorization: authHeader } : {},
    };
    const ctx = {
      getHandler: () => ({}),
      getClass: () => ({}),
      switchToHttp: () => ({ getRequest: () => req }),
    } as unknown as ExecutionContext;
    return { ctx, req };
  }

  it('registers a new user, hashes password & verification code, and issues access + refresh tokens', async () => {
    const prisma = makePrismaMock();
    prisma.user.findUnique.mockResolvedValue(null);
    prisma.user.create.mockImplementation(async ({ data }: { data: Record<string, unknown> }) => ({
      id: 'user-1',
      tokenVersion: 0,
      ...data,
    }));
    prisma.user.update.mockResolvedValue({});

    const service = new AuthService(prisma as any, jwtService, configService, usersService as any);
    const result = await service.register({
      email: 'Runner@Example.com',
      password: 'StrongPassword123!',
      display_name: 'Sara',
      weight_kg: 60,
      daily_goal_km: 6,
    });

    expect(result.user.id).toBe('user-1');
    expect(result.user.email).toBe('runner@example.com');
    expect(result.access_token).toBeTruthy();
    expect(result.refresh_token).toBeTruthy();
    const createData = prisma.user.create.mock.calls[0][0].data;
    expect(createData.passwordHash).not.toBe('StrongPassword123!');
    expect(await bcrypt.compare('StrongPassword123!', createData.passwordHash)).toBe(true);
    expect(createData.emailVerified).toBe(false);
    expect(createData.emailVerificationTokenHash).toMatch(/^[a-f0-9]{64}$/);
    expect(prisma.user.update).toHaveBeenCalledWith(
      expect.objectContaining({
        where: { id: 'user-1' },
        data: { refreshTokenHash: hashToken(result.refresh_token) },
      }),
    );

    const decoded = jwtService.decode(result.access_token) as Record<string, unknown>;
    expect(decoded.type).toBe('access');
    expect(decoded.tv).toBe(0);
  });

  it('rejects duplicate email registration with ConflictException (409)', async () => {
    const prisma = makePrismaMock();
    prisma.user.findUnique.mockResolvedValue({ id: 'existing-user' });
    const service = new AuthService(prisma as any, jwtService, configService, usersService as any);

    await expect(
      service.register({
        email: 'dup@example.com',
        password: 'StrongPassword123!',
        display_name: 'Dup',
      }),
    ).rejects.toThrow(ConflictException);
  });

  it('maps concurrent P2002 database conflict on register to ConflictException (409)', async () => {
    const prisma = makePrismaMock();
    prisma.user.findUnique.mockResolvedValue(null);
    prisma.user.create.mockRejectedValue(
      new Prisma.PrismaClientKnownRequestError('Unique constraint', {
        code: 'P2002',
        clientVersion: '5.22.0',
      }),
    );
    const service = new AuthService(prisma as any, jwtService, configService, usersService as any);

    await expect(
      service.register({
        email: 'race@example.com',
        password: 'StrongPassword123!',
        display_name: 'Race',
      }),
    ).rejects.toThrow(ConflictException);
  });

  it('logs in valid user and rejects wrong password or guest user', async () => {
    const prisma = makePrismaMock();
    const passwordHash = await bcrypt.hash('ValidPass123!', 4);
    prisma.user.findUnique.mockResolvedValue({
      id: 'user-2',
      email: 'ali@example.com',
      passwordHash,
      displayName: 'Ali',
      friendCode: 'WTABC123',
      isGuest: false,
      tokenVersion: 2,
    });
    prisma.user.update.mockResolvedValue({});

    const service = new AuthService(prisma as any, jwtService, configService, usersService as any);
    const ok = await service.login({ email: 'ALI@example.com', password: 'ValidPass123!' });
    expect(ok.access_token).toBeTruthy();
    const decoded = jwtService.decode(ok.access_token) as Record<string, unknown>;
    expect(decoded.tv).toBe(2);

    await expect(
      service.login({ email: 'ali@example.com', password: 'WrongPassword!' }),
    ).rejects.toThrow(UnauthorizedException);

    prisma.user.findUnique.mockResolvedValue({
      id: 'guest-1',
      email: null,
      passwordHash: null,
      isGuest: true,
    });
    await expect(
      service.login({ email: 'guest@example.com', password: 'ValidPass123!' }),
    ).rejects.toThrow(UnauthorizedException);
  });

  it('rotates valid refresh token, enforces tokenVersion, rejects expired/revoked refresh token, and revokes on logout', async () => {
    const prisma = makePrismaMock();
    const service = new AuthService(prisma as any, jwtService, configService, usersService as any);
    const validRefresh = await jwtService.signAsync(
      { sub: 'user-3', type: 'refresh', tv: 1 },
      { secret: configValues.JWT_REFRESH_SECRET, expiresIn: '1h' },
    );
    const expiredRefresh = await jwtService.signAsync(
      { sub: 'user-3', type: 'refresh', tv: 1 },
      { secret: configValues.JWT_REFRESH_SECRET, expiresIn: -10 },
    );

    prisma.user.findUnique.mockResolvedValue({
      id: 'user-3',
      email: 'm@example.com',
      displayName: 'Mary',
      friendCode: 'WTMARY01',
      isGuest: false,
      tokenVersion: 1,
      refreshTokenHash: hashToken(validRefresh),
    });
    prisma.user.update.mockResolvedValue({});

    const rotated = await service.refreshTokens(validRefresh);
    expect(rotated.access_token).toBeTruthy();
    expect(rotated.refresh_token).toBeTruthy();

    await expect(service.refreshTokens(expiredRefresh)).rejects.toThrow(UnauthorizedException);

    prisma.user.findUnique.mockResolvedValue({
      id: 'user-3',
      tokenVersion: 2,
      refreshTokenHash: hashToken(validRefresh),
    });
    await expect(service.refreshTokens(validRefresh)).rejects.toThrow(UnauthorizedException);

    prisma.user.findUnique.mockResolvedValue({
      id: 'user-3',
      tokenVersion: 1,
      refreshTokenHash: null,
    });
    await expect(service.refreshTokens(validRefresh)).rejects.toThrow(UnauthorizedException);

    await service.logout('user-3');
    expect(prisma.user.update).toHaveBeenLastCalledWith({
      where: { id: 'user-3' },
      data: {
        refreshTokenHash: null,
        tokenVersion: { increment: 1 },
      },
    });
  });

  it('supports backend password reset request & confirm with token revocation', async () => {
    const prisma = makePrismaMock();
    const service = new AuthService(prisma as any, jwtService, configService, usersService as any);

    // Non-existent user returns generic response without disclosing account existence
    prisma.user.findUnique.mockResolvedValueOnce(null);
    const missingResp = await service.requestPasswordReset('nobody@example.com');
    expect(missingResp.requested).toBe(true);
    expect(prisma.user.update).not.toHaveBeenCalled();

    // Existing user stores hashed 6-digit code
    prisma.user.findUnique.mockResolvedValueOnce({
      id: 'user-reset',
      email: 'reset@example.com',
      isGuest: false,
    });
    prisma.user.update.mockResolvedValue({});
    const okResp = await service.requestPasswordReset('Reset@Example.com');
    expect(okResp.requested).toBe(true);
    expect(prisma.user.update).toHaveBeenCalledWith(
      expect.objectContaining({
        where: { id: 'user-reset' },
        data: expect.objectContaining({
          passwordResetTokenHash: expect.stringMatching(/^[a-f0-9]{64}$/),
          passwordResetExpiresAt: expect.any(Date),
        }),
      }),
    );

    // Confirm rejects invalid code
    prisma.user.findUnique.mockResolvedValueOnce({
      id: 'user-reset',
      isGuest: false,
      passwordResetTokenHash: hashToken('654321'),
      passwordResetExpiresAt: new Date(Date.now() + 60_000),
    });
    await expect(
      service.confirmPasswordReset({
        email: 'reset@example.com',
        code: '111111',
        new_password: 'NewStrongPassword1!',
      }),
    ).rejects.toThrow(BadRequestException);

    // Confirm accepts valid code, hashes password, clears code & increments tokenVersion
    prisma.user.findUnique.mockResolvedValueOnce({
      id: 'user-reset',
      isGuest: false,
      passwordResetTokenHash: hashToken('654321'),
      passwordResetExpiresAt: new Date(Date.now() + 60_000),
    });
    const resetResult = await service.confirmPasswordReset({
      email: 'reset@example.com',
      code: '654321',
      new_password: 'NewStrongPassword1!',
    });
    expect(resetResult).toEqual({ reset: true });
    const updateData = prisma.user.update.mock.calls[prisma.user.update.mock.calls.length - 1][0].data;
    expect(await bcrypt.compare('NewStrongPassword1!', updateData.passwordHash)).toBe(true);
    expect(updateData.passwordResetTokenHash).toBeNull();
    expect(updateData.refreshTokenHash).toBeNull();
    expect(updateData.tokenVersion).toEqual({ increment: 1 });
  });

  it('supports backend email verification request & confirm', async () => {
    const prisma = makePrismaMock();
    const service = new AuthService(prisma as any, jwtService, configService, usersService as any);

    prisma.user.findUnique.mockResolvedValueOnce({
      id: 'user-ver',
      email: 'verify@example.com',
      emailVerified: false,
      isGuest: false,
    });
    prisma.user.update.mockResolvedValue({});
    const reqResp = await service.requestEmailVerification('user-ver');
    expect(reqResp.sent).toBe(true);
    expect(reqResp.email_verified).toBe(false);

    // Confirm rejects expired code
    prisma.user.findUnique.mockResolvedValueOnce({
      id: 'user-ver',
      emailVerified: false,
      emailVerificationTokenHash: hashToken('246810'),
      emailVerificationExpiresAt: new Date(Date.now() - 1000),
    });
    await expect(service.confirmEmailVerification('user-ver', '246810')).rejects.toThrow(
      BadRequestException,
    );

    // Confirm accepts valid unexpired code
    prisma.user.findUnique.mockResolvedValueOnce({
      id: 'user-ver',
      emailVerified: false,
      emailVerificationTokenHash: hashToken('246810'),
      emailVerificationExpiresAt: new Date(Date.now() + 60_000),
    });
    await expect(service.confirmEmailVerification('user-ver', '246810')).resolves.toEqual({
      email_verified: true,
    });
  });

  it('JwtAuthGuard rejects missing token on protected route and delegates strictly to backend JWT', async () => {
    const reflector = { getAllAndOverride: jest.fn().mockReturnValue(false) } as unknown as Reflector;
    const guard = new JwtAuthGuard(reflector);
    const superSpy = jest
      .spyOn(Object.getPrototypeOf(JwtAuthGuard.prototype), 'canActivate')
      .mockResolvedValueOnce(true);

    const { ctx: noTokenCtx } = makeContext();
    await expect(guard.canActivate(noTokenCtx)).rejects.toThrow(UnauthorizedException);
    expect(superSpy).not.toHaveBeenCalled();

    const { ctx: tokenCtx } = makeContext('Bearer backend-jwt-token');
    const allowed = await guard.canActivate(tokenCtx);
    expect(allowed).toBe(true);
    expect(superSpy).toHaveBeenCalledTimes(1);
    superSpy.mockRestore();
  });

  it('JwtAuthGuard permits @OptionalAuth() routes without a token', async () => {
    const reflector = {
      getAllAndOverride: jest.fn((key: string) => key === 'isOptionalAuth'),
    } as unknown as Reflector;
    const guard = new JwtAuthGuard(reflector);
    const { ctx } = makeContext();
    await expect(guard.canActivate(ctx)).resolves.toBe(true);
  });

  it('GlobalExceptionFilter returns clean JSON (never HTML) for 403', () => {
    const filter = new GlobalExceptionFilter();
    const status = jest.fn().mockReturnThis();
    const json = jest.fn();
    const host = {
      switchToHttp: () => ({
        getRequest: () => ({ method: 'POST', url: '/api/v1/auth/register', headers: {} }),
        getResponse: () => ({ status, json }),
      }),
    } as any;

    filter.catch(new ForbiddenException('Forbidden resource'), host);
    expect(status).toHaveBeenCalledWith(403);
    expect(json).toHaveBeenCalledWith(
      expect.objectContaining({
        success: false,
        data: null,
        message: expect.any(String),
      }),
    );
    expect(json.mock.calls[0][0].message).not.toContain('<html');
  });
});

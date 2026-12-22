import { HttpStatus, NotFoundException } from '@nestjs/common';
import { GlobalExceptionFilter } from '../common/filters/http-exception.filter';
import { UsersService } from './users.service';

describe('UsersService locale & GlobalExceptionFilter', () => {
  const baseUser = {
    id: 'user-1',
    firebaseUid: 'fb-1',
    email: 'runner@example.com',
    emailVerified: true,
    passwordHash: null,
    displayName: 'Sara',
    avatarUrl: null,
    bio: null,
    friendCode: 'WT1234',
    isGuest: false,
    weightKg: 65,
    dailyGoalKm: 5,
    preferredLocale: 'fa',
    totalDistanceMeters: 12000,
    totalWins: 2,
    level: 2,
    totalCalories: 800,
    racesCompleted: 3,
    refreshTokenHash: null,
    lastSeenAt: null,
    createdAt: new Date('2026-01-01T00:00:00Z'),
    updatedAt: new Date('2026-01-02T00:00:00Z'),
  };

  it('returns and updates preferred_locale safely', async () => {
    const prisma = {
      user: {
        findUnique: jest.fn().mockResolvedValue({ preferredLocale: 'fa' }),
        update: jest.fn().mockResolvedValue({
          preferredLocale: 'zh-Hant',
          updatedAt: new Date('2026-01-03T00:00:00Z'),
        }),
      },
    } as any;
    const firebaseAdmin = { deleteFirebaseUser: jest.fn() } as any;
    const service = new UsersService(prisma, firebaseAdmin);

    await expect(service.getLocale('user-1')).resolves.toEqual({
      preferred_locale: 'fa',
    });

    const updated = await service.updateLocale('user-1', 'zh-TW');
    expect(prisma.user.update).toHaveBeenCalledWith({
      where: { id: 'user-1' },
      data: { preferredLocale: 'zh-Hant' },
      select: { preferredLocale: true, updatedAt: true },
    });
    expect(updated.preferred_locale).toBe('zh-Hant');

    const formatted = service.formatPublicUser(baseUser as any, true);
    expect(formatted.preferred_locale).toBe('fa');
    const publicOnly = service.formatPublicUser(baseUser as any, false);
    expect((publicOnly as any).preferred_locale).toBeUndefined();
  });

  it('throws NotFoundException when user does not exist', async () => {
    const prisma = {
      user: {
        findUnique: jest.fn().mockResolvedValue(null),
      },
    } as any;
    const service = new UsersService(prisma, {} as any);
    await expect(service.getLocale('missing')).rejects.toThrow(NotFoundException);
  });

  it('localizes generic HTTP error messages using Accept-Language while preserving status and error_code', () => {
    const filter = new GlobalExceptionFilter();
    const jsonMock = jest.fn();
    const statusMock = jest.fn().mockReturnValue({ json: jsonMock });
    const host = {
      switchToHttp: () => ({
        getResponse: () => ({ status: statusMock }),
        getRequest: () => ({
          headers: { 'accept-language': 'fa-IR,en;q=0.5' },
          method: 'GET',
          url: '/api/users/me',
        }),
      }),
    } as any;

    filter.catch(new NotFoundException({ message: 'Not Found', error_code: 'RESOURCE_MISSING' }), host);
    expect(statusMock).toHaveBeenCalledWith(HttpStatus.NOT_FOUND);
    expect(jsonMock).toHaveBeenCalledWith({
      success: false,
      data: null,
      message: 'منبع درخواستی یافت نشد.',
      error_code: 'RESOURCE_MISSING',
    });
  });
});

import {
  ExecutionContext,
  Injectable,
  UnauthorizedException,
} from '@nestjs/common';
import { Reflector } from '@nestjs/core';
import { AuthGuard } from '@nestjs/passport';
import { Request } from 'express';
import { IS_OPTIONAL_AUTH_KEY, IS_PUBLIC_KEY } from '../decorators/public.decorator';
import { generateShortCode } from '../utils/code-generator.util';
import { FirebaseAdminService } from '../../firebase/firebase-admin.service';
import { PrismaService } from '../../prisma/prisma.service';

@Injectable()
export class JwtAuthGuard extends AuthGuard('jwt') {
  constructor(
    private readonly reflector: Reflector,
    private readonly firebaseAdmin: FirebaseAdminService,
    private readonly prisma: PrismaService,
  ) {
    super();
  }

  async canActivate(context: ExecutionContext): Promise<boolean> {
    const isPublic = this.reflector.getAllAndOverride<boolean>(IS_PUBLIC_KEY, [
      context.getHandler(),
      context.getClass(),
    ]);
    if (isPublic) {
      return true;
    }

    const isOptionalAuth = this.reflector.getAllAndOverride<boolean>(
      IS_OPTIONAL_AUTH_KEY,
      [context.getHandler(), context.getClass()],
    );

    const request = context.switchToHttp().getRequest<Request>();
    const authHeader = request.headers.authorization ?? '';
    const token = authHeader.startsWith('Bearer ')
      ? authHeader.slice(7).trim()
      : '';

    if (!token) {
      if (isOptionalAuth) {
        return true;
      }
      throw new UnauthorizedException('Authentication token is required.');
    }

    // 1. Prefer Firebase ID Token verification when Firebase Admin is configured
    if (this.firebaseAdmin.isConfigured()) {
      const decoded = await this.firebaseAdmin.verifyIdToken(token);
      if (decoded) {
        let user = await this.prisma.user.findUnique({
          where: { firebaseUid: decoded.uid },
        });

        if (!user && decoded.email) {
          const normalizedEmail = decoded.email.trim().toLowerCase();
          const byEmail = await this.prisma.user.findUnique({
            where: { email: normalizedEmail },
          });
          if (byEmail) {
            user = await this.prisma.user.update({
              where: { id: byEmail.id },
              data: {
                firebaseUid: decoded.uid,
                emailVerified: decoded.emailVerified,
              },
            });
          }
        }

        if (!user) {
          const displayName =
            decoded.name?.trim() ||
            decoded.email?.split('@')[0] ||
            'Runner';
          user = await this.prisma.user.create({
            data: {
              firebaseUid: decoded.uid,
              email: decoded.email?.trim().toLowerCase() || null,
              emailVerified: decoded.emailVerified,
              displayName: displayName.slice(0, 80),
              avatarUrl: decoded.picture || null,
              friendCode: await this.generateUniqueFriendCode(),
              isGuest: false,
            },
          });
        }

        (request as Request & { user: unknown }).user = {
          id: user.id,
          firebaseUid: user.firebaseUid,
          email: user.email,
          displayName: user.displayName,
          isGuest: user.isGuest,
        };
        return true;
      }
    }

    // 2. Fallback to backend JWT access token verification
    if (isOptionalAuth) {
      try {
        return Boolean(await super.canActivate(context));
      } catch {
        return true;
      }
    }
    return Boolean(await super.canActivate(context));
  }

  private async generateUniqueFriendCode(): Promise<string> {
    for (let i = 0; i < 6; i++) {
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

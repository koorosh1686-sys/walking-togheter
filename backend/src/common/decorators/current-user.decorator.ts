import { createParamDecorator, ExecutionContext } from '@nestjs/common';

import { UserRole } from '@prisma/client';

export interface AuthenticatedUser {
  id: string;
  email: string | null;
  displayName: string;
  isGuest: boolean;
  role?: UserRole;
  username?: string | null;
}

export const CurrentUser = createParamDecorator(
  (_data: unknown, ctx: ExecutionContext): AuthenticatedUser => {
    const request = ctx.switchToHttp().getRequest<{ user: AuthenticatedUser }>();
    return request.user;
  },
);

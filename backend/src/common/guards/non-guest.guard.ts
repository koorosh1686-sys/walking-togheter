import {
  CanActivate,
  ExecutionContext,
  ForbiddenException,
  Injectable,
} from '@nestjs/common';
import { AuthenticatedUser } from '../decorators/current-user.decorator';

/**
 * Restricts social & competitive endpoints from limited Guest sessions.
 */
@Injectable()
export class NonGuestGuard implements CanActivate {
  canActivate(context: ExecutionContext): boolean {
    const request = context.switchToHttp().getRequest<{ user?: AuthenticatedUser }>();
    if (!request.user) {
      return false;
    }
    if (request.user.isGuest) {
      throw new ForbiddenException(
        'Guest accounts have limited access. Register or sign in with an email account to use this feature.',
      );
    }
    return true;
  }
}

import {
  ArgumentsHost,
  Catch,
  ExceptionFilter,
  HttpException,
  HttpStatus,
  Logger,
} from '@nestjs/common';
import { Prisma } from '@prisma/client';
import { Request, Response } from 'express';
import { getErrorMessage, resolveAcceptLanguage } from '../../i18n/locales';

@Catch()
export class GlobalExceptionFilter implements ExceptionFilter {
  private readonly logger = new Logger(GlobalExceptionFilter.name);

  catch(exception: unknown, host: ArgumentsHost) {
    const ctx = host.switchToHttp();
    const response = ctx.getResponse<Response>();
    const request = ctx.getRequest<Request>();
    const locale = resolveAcceptLanguage(request?.headers?.['accept-language']);

    let status = HttpStatus.INTERNAL_SERVER_ERROR;
    let message = getErrorMessage(locale, 'internal_error');
    let errors: string[] | undefined;
    let errorCode: string | undefined;

    if (exception instanceof HttpException) {
      status = exception.getStatus();
      const body = exception.getResponse();
      if (typeof body === 'string') {
        message = body;
      } else if (body && typeof body === 'object') {
        const resObj = body as Record<string, unknown>;
        if (typeof resObj.error_code === 'string') {
          errorCode = resObj.error_code;
        } else if (typeof resObj.code === 'string') {
          errorCode = resObj.code;
        }
        if (Array.isArray(resObj.message)) {
          errors = resObj.message.map(String);
          message = errors[0] ?? getErrorMessage(locale, 'validation_failed');
        } else if (typeof resObj.message === 'string') {
          message = resObj.message;
        }
      }

      const lower = message.trim().toLowerCase();
      if (status === HttpStatus.UNAUTHORIZED && lower === 'unauthorized') {
        message = getErrorMessage(locale, 'unauthorized');
      } else if (
        status === HttpStatus.FORBIDDEN &&
        (lower === 'forbidden' || lower === 'forbidden resource')
      ) {
        message = getErrorMessage(locale, 'forbidden');
      } else if (status === HttpStatus.NOT_FOUND && lower === 'not found') {
        message = getErrorMessage(locale, 'not_found');
      } else if (
        status === HttpStatus.TOO_MANY_REQUESTS &&
        lower.includes('too many requests')
      ) {
        message = getErrorMessage(locale, 'too_many_requests');
      } else if (
        status === HttpStatus.INTERNAL_SERVER_ERROR &&
        lower === 'internal server error'
      ) {
        message = getErrorMessage(locale, 'internal_error');
      }
    } else if (exception instanceof Prisma.PrismaClientKnownRequestError) {
      errorCode = exception.code;
      if (exception.code === 'P2002') {
        status = HttpStatus.CONFLICT;
        message = getErrorMessage(locale, 'unique_conflict');
      } else if (exception.code === 'P2025') {
        status = HttpStatus.NOT_FOUND;
        message = getErrorMessage(locale, 'not_found');
      } else if (exception.code === 'P2003') {
        status = HttpStatus.BAD_REQUEST;
        message = getErrorMessage(locale, 'foreign_key_invalid');
      } else {
        this.logger.error(`Prisma error ${exception.code}`, exception.stack);
      }
    } else if (exception instanceof Error) {
      this.logger.error(
        `Unhandled error on ${request.method} ${request.url}: ${exception.message}`,
        exception.stack,
      );
    }

    response.status(status).json({
      success: false,
      data: null,
      message,
      ...(errorCode ? { error_code: errorCode } : {}),
      ...(errors ? { errors } : {}),
    });
  }
}

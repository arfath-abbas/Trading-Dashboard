import { HttpErrorResponse, HttpInterceptorFn } from '@angular/common/http';
import { inject } from '@angular/core';
import { catchError, throwError } from 'rxjs';
import { GuestSession } from './guest-session';

/** API paths that need the guest's token. Market data is public and sent without it. */
const PROTECTED = ['/api/account', '/api/orders'];

/**
 * Adds the guest's token to trading API calls, and ends the session if the server says the token
 * is no longer valid (expired guest, or a gateway restarted without a fixed signing key).
 */
export const authInterceptor: HttpInterceptorFn = (request, next) => {
  if (!PROTECTED.some((path) => request.url.startsWith(path))) {
    return next(request);
  }
  const session = inject(GuestSession);
  const token = session.token();
  const authorized = token ? request.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : request;
  return next(authorized).pipe(
    catchError((error: unknown) => {
      if (error instanceof HttpErrorResponse && error.status === 401) {
        session.clear();
      }
      return throwError(() => error);
    }),
  );
};

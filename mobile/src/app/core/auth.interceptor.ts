import { HttpErrorResponse, HttpInterceptorFn, HttpRequest } from '@angular/common/http';
import { inject } from '@angular/core';
import { Router } from '@angular/router';
import { catchError, switchMap, throwError } from 'rxjs';
import { AuthService } from './auth.service';
import { API_BASE } from './config';

const PUBLIC = ['/auth/login', '/auth/refresh', '/auth/logout'];
const isApi = (url: string) => url.startsWith(API_BASE);
const isPublic = (url: string) => PUBLIC.some((p) => url.includes(p));
const withToken = (req: HttpRequest<unknown>, token: string | null) =>
  token ? req.clone({ setHeaders: { Authorization: `Bearer ${token}` } }) : req;

/** Adds the access token to calls to the firm's server; on a 401 it refreshes once and retries, else signs out. */
export const authInterceptor: HttpInterceptorFn = (req, next) => {
  if (!isApi(req.url) || isPublic(req.url)) return next(req);
  const auth = inject(AuthService);
  const router = inject(Router);
  return next(withToken(req, auth.accessToken())).pipe(
    catchError((err: unknown) => {
      if (!(err instanceof HttpErrorResponse) || err.status !== 401) return throwError(() => err);
      return auth.refresh().pipe(
        switchMap((token) => next(withToken(req, token))),
        catchError((e) => {
          auth.clear().subscribe(() => router.navigate(['/login']));
          return throwError(() => e);
        }),
      );
    }),
  );
};

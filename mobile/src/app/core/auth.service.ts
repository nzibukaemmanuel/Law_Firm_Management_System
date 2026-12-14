import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, catchError, finalize, from, map, of, shareReplay, switchMap, tap, throwError } from 'rxjs';
import { API_BASE } from './config';
import { ApiEnvelope, AuthResponse, UserSummary } from './models';
import { TokenStore } from './token-store';

const MOBILE = { 'X-Lexora-Client': 'mobile' };

/**
 * The signed-in session. The short-lived access token lives in memory; the refresh token is kept in the device's
 * secure store and is rotated on every use. Checks made here only decide what to show: the server enforces access.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private readonly store = inject(TokenStore);
  private token: string | null = null;
  private refreshing$?: Observable<string>;

  readonly user = signal<UserSummary | null>(null);
  readonly isAuthenticated = computed(() => this.user() !== null);

  accessToken(): string | null { return this.token; }

  hasAny(codes: string[] | undefined): boolean {
    if (!codes?.length) return true;
    const mine = new Set(this.user()?.permissions ?? []);
    return codes.some((c) => mine.has(c));
  }

  login(email: string, password: string, mfaCode?: string): Observable<UserSummary> {
    return this.http
      .post<ApiEnvelope<AuthResponse>>(`${API_BASE}/auth/login`, { email, password, mfaCode: mfaCode || undefined }, { headers: MOBILE })
      .pipe(switchMap((r) => this.accept(r.data!)));
  }

  /** One refresh at a time: refresh tokens are single-use, so parallel calls must share the same request. */
  refresh(): Observable<string> {
    this.refreshing$ ??= from(this.store.get()).pipe(
      switchMap((saved) => {
        if (!saved) return throwError(() => new Error('no saved session'));
        return this.http.post<ApiEnvelope<AuthResponse>>(`${API_BASE}/auth/refresh`, { refreshToken: saved }, { headers: MOBILE });
      }),
      switchMap((r) => this.accept(r.data!)),
      map(() => this.token!),
      finalize(() => (this.refreshing$ = undefined)),
      shareReplay({ bufferSize: 1, refCount: false }),
    );
    return this.refreshing$;
  }

  /** At start-up: resume the saved session if there is one. */
  restore(): Observable<boolean> {
    return this.refresh().pipe(map(() => true), catchError(() => of(false)));
  }

  signOut(): Observable<void> {
    return from(this.store.get()).pipe(
      switchMap((saved) => (saved
        ? this.http.post<void>(`${API_BASE}/auth/logout`, { refreshToken: saved }, { headers: MOBILE }).pipe(catchError(() => of(undefined)))
        : of(undefined))),
      switchMap(() => this.clear()),
    );
  }

  /** Forget the session on this device (does not call the server). */
  clear(): Observable<void> {
    this.token = null;
    this.user.set(null);
    return from(this.store.clear());
  }

  private accept(r: AuthResponse): Observable<UserSummary> {
    this.token = r.accessToken;
    this.user.set(r.user);
    return (r.refreshToken ? from(this.store.set(r.refreshToken)) : of(undefined)).pipe(map(() => r.user));
  }
}

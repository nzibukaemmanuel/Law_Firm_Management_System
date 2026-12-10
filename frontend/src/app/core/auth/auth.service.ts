import { HttpClient } from '@angular/common/http';
import { Injectable, computed, inject, signal } from '@angular/core';
import { Observable, catchError, finalize, map, of, shareReplay, tap } from 'rxjs';
import { ApiResponse } from '../api.service';
import { AuthResponse, UserSummary } from '../models';

const AUTH = '/api/v1/auth';

/**
 * Holds the session. The access token lives only in memory; the refresh token is an HttpOnly cookie the
 * browser sends to /auth only, so scripts (and XSS) can never read it. Frontend checks here are for UX only -
 * the backend enforces every permission.
 */
@Injectable({ providedIn: 'root' })
export class AuthService {
  private readonly http = inject(HttpClient);
  private token: string | null = null;
  private refreshing$?: Observable<string>;

  private readonly _user = signal<UserSummary | null>(null);
  readonly user = this._user.asReadonly();
  readonly isAuthenticated = computed(() => this._user() !== null);
  private readonly permissionSet = computed(() => new Set(this._user()?.permissions ?? []));

  accessToken(): string | null { return this.token; }

  hasAny(codes: string[] | undefined): boolean {
    if (!codes || codes.length === 0) return true;
    const set = this.permissionSet();
    return codes.some((c) => set.has(c));
  }

  login(email: string, password: string, mfaCode?: string): Observable<UserSummary> {
    return this.http
      .post<ApiResponse<AuthResponse>>(`${AUTH}/login`, { email, password, mfaCode: mfaCode || undefined }, { withCredentials: true })
      .pipe(map((r) => this.accept(r.data!)));
  }

  /** Single-flight refresh: concurrent callers share one request (rotating tokens forbid parallel use). */
  refresh(): Observable<string> {
    this.refreshing$ ??= this.http
      .post<ApiResponse<AuthResponse>>(`${AUTH}/refresh`, {}, { withCredentials: true })
      .pipe(
        map((r) => { this.accept(r.data!); return this.token!; }),
        finalize(() => (this.refreshing$ = undefined)),
        shareReplay({ bufferSize: 1, refCount: false }),
      );
    return this.refreshing$;
  }

  /** Called once at start-up: resumes the session if a valid refresh cookie exists. */
  restore(): Observable<boolean> {
    return this.refresh().pipe(map(() => true), catchError(() => { this.clear(); return of(false); }));
  }

  logout(): Observable<void> {
    return this.http.post<void>(`${AUTH}/logout`, {}, { withCredentials: true }).pipe(
      catchError(() => of(undefined)),
      tap(() => this.clear()),
      map(() => undefined),
    );
  }

  reloadProfile(): Observable<UserSummary> {
    return this.http.get<ApiResponse<UserSummary>>(`${AUTH}/me`).pipe(
      map((r) => r.data!),
      tap((u) => this._user.set(u)),
    );
  }

  clear(): void {
    this.token = null;
    this._user.set(null);
  }

  private accept(r: AuthResponse): UserSummary {
    this.token = r.accessToken;
    this._user.set(r.user);
    return r.user;
  }
}
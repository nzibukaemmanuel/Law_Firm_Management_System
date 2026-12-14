import { HttpClient, HttpErrorResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';
import { API_BASE } from './config';
import { ApiEnvelope } from './models';

/** Thin wrapper that adds the server address and unwraps the {success, data} envelope. */
@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);

  get<T>(path: string, params?: Record<string, string | number | boolean | undefined>): Observable<T> {
    const clean = Object.fromEntries(Object.entries(params ?? {}).filter(([, v]) => v !== undefined && v !== '')) as Record<string, string | number | boolean>;
    return this.http.get<ApiEnvelope<T>>(`${API_BASE}${path}`, { params: clean }).pipe(map((r) => r.data as T));
  }

  post<T>(path: string, body?: unknown): Observable<T> {
    return this.http.post<ApiEnvelope<T> | null>(`${API_BASE}${path}`, body ?? {}).pipe(map((r) => r?.data as T));
  }
}

/** A message that is safe to show a person: the server's own words when it sent some, else something plain. */
export function errorMessage(e: unknown): string {
  if (e instanceof HttpErrorResponse) {
    if (e.status === 0) return "Can't reach the firm's server. Check your connection and try again.";
    const m = (e.error as ApiEnvelope<unknown> | null)?.error?.message;
    if (m) return m;
    if (e.status === 403) return 'You do not have access to this.';
    if (e.status >= 500) return 'Something went wrong on the server. Please try again shortly.';
  }
  return 'Something went wrong. Please try again.';
}

export function errorCode(e: unknown): string | undefined {
  return e instanceof HttpErrorResponse ? (e.error as ApiEnvelope<unknown> | null)?.error?.code : undefined;
}

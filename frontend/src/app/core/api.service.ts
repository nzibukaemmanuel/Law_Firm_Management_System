import { HttpClient, HttpErrorResponse, HttpResponse } from '@angular/common/http';
import { Injectable, inject } from '@angular/core';
import { Observable, map } from 'rxjs';

/** Mirrors the backend ApiResponse envelope. */
export interface ApiResponse<T> {
  success: boolean;
  data?: T;
  error?: { code: string; message: string; fields?: { field: string; message: string }[]; correlationId?: string };
  timestamp: string;
}

/** Single entry point for backend calls; unwraps the response envelope. */
@Injectable({ providedIn: 'root' })
export class ApiService {
  private readonly http = inject(HttpClient);
  private readonly base = '/api/v1';

  get<T>(path: string): Observable<T> {
    return this.http.get<ApiResponse<T>>(`${this.base}${path}`).pipe(map((r) => r?.data as T));
  }
  post<T>(path: string, body?: unknown): Observable<T> {
    return this.http.post<ApiResponse<T> | null>(`${this.base}${path}`, body ?? {}).pipe(map((r) => r?.data as T));
  }
  put<T>(path: string, body?: unknown): Observable<T> {
    return this.http.put<ApiResponse<T> | null>(`${this.base}${path}`, body ?? {}).pipe(map((r) => r?.data as T));
  }
  /** Multipart upload; the browser sets the boundary header. */
  upload<T>(path: string, form: FormData): Observable<T> {
    return this.http.post<ApiResponse<T> | null>(`${this.base}${path}`, form).pipe(map((r) => r?.data as T));
  }
  /** Authenticated binary download (a plain link would not carry the bearer token). */
  blob(path: string): Observable<HttpResponse<Blob>> {
    return this.http.get(`${this.base}${path}`, { responseType: 'blob', observe: 'response' });
  }
  delete<T>(path: string): Observable<T> {
    return this.http.delete<ApiResponse<T> | null>(`${this.base}${path}`).pipe(map((r) => r?.data as T));
  }
}

/** Extracts a user-presentable message from a failed API call. */
export function errorMessage(e: unknown, fallback = 'Something went wrong. Please try again.'): string {
  if (e instanceof HttpErrorResponse) {
    const err = (e.error as ApiResponse<unknown> | null)?.error;
    if (err?.fields?.length) return err.fields.map((f) => f.message).join(' ');
    if (err?.message) return err.message;
    if (e.status === 0) return 'Cannot reach the server. Check your connection.';
    if (e.status === 429) return 'Too many attempts. Please wait a minute and try again.';
  }
  return fallback;
}

export function errorCode(e: unknown): string | undefined {
  return e instanceof HttpErrorResponse ? (e.error as ApiResponse<unknown> | null)?.error?.code : undefined;
}
/** Triggers a browser download for a blob that was fetched with the auth header. */
export function saveBlob(blob: Blob, filename: string): void {
  const url = URL.createObjectURL(blob);
  const a = document.createElement('a');
  a.href = url;
  a.download = filename;
  a.click();
  URL.revokeObjectURL(url);
}

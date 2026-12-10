import { HttpClient } from '@angular/common/http';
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
    return this.http.get<ApiResponse<T>>(`${this.base}${path}`).pipe(map((r) => r.data as T));
  }
}
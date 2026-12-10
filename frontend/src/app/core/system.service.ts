import { Injectable, inject } from '@angular/core';
import { Observable } from 'rxjs';
import { ApiService } from './api.service';

export interface SystemInfo { name: string; product: string; tagline: string; apiVersion: string; }

@Injectable({ providedIn: 'root' })
export class SystemService {
  private readonly api = inject(ApiService);
  info(): Observable<SystemInfo> { return this.api.get<SystemInfo>('/system/info'); }
}
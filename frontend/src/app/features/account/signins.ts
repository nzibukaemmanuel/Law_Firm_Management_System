import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';

interface SignIn { id: string; device: string; ip: string | null; signedInAt: string; lastUsedAt: string; current: boolean }

/** Where the person is signed in, with a way to end the other sign-ins (a lost phone, a shared computer). */
@Component({
  selector: 'lx-signins',
  imports: [DatePipe],
  template: `
    <div class="mt-3">
      @if (error()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      <ul class="divide-y divide-navy/10 text-sm" aria-label="Where you are signed in">
        @for (s of items(); track s.id) {
          <li class="flex flex-wrap items-center justify-between gap-2 py-2">
            <div>
              <p class="font-medium">{{ s.device }} @if (s.current) { <span class="lx-badge-success ml-1">This device</span> }</p>
              <p class="text-xs text-navy/60">Signed in {{ s.signedInAt | date: 'd MMM y, HH:mm' }} · last active {{ s.lastUsedAt | date: 'd MMM y, HH:mm' }}@if (s.ip) { · {{ s.ip }} }</p>
            </div>
            @if (!s.current) { <button class="lx-btn-ghost" type="button" (click)="end(s)">Sign out</button> }
          </li>
        }
      </ul>
      @if (others() > 0) {
        <button class="lx-btn-ghost mt-3" type="button" (click)="endOthers()">Sign out the other {{ others() }} {{ others() === 1 ? 'device' : 'devices' }}</button>
      }
      @if (notice()) { <p class="mt-2 text-sm text-success" role="status">{{ notice() }}</p> }
    </div>
  `,
})
export class SignIns {
  private readonly api = inject(ApiService);
  protected readonly items = signal<SignIn[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  constructor() { this.load(); }

  protected others(): number { return this.items().filter((s) => !s.current).length; }

  private load(): void {
    this.api.get<SignIn[]>('/auth/sessions').subscribe({ next: (x) => this.items.set(x), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected end(s: SignIn): void {
    this.error.set(null);
    this.api.delete(`/auth/sessions/${s.id}`).subscribe({
      next: () => { this.items.update((l) => l.filter((x) => x.id !== s.id)); this.notice.set('Signed out ' + s.device + '.'); },
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected endOthers(): void {
    this.error.set(null);
    this.api.post<{ ended: number }>('/auth/sessions/end-others').subscribe({
      next: (r) => { this.items.update((l) => l.filter((x) => x.current)); this.notice.set(`Signed out ${r.ended} other ${r.ended === 1 ? 'device' : 'devices'}.`); },
      error: (e) => this.error.set(errorMessage(e)),
    });
  }
}

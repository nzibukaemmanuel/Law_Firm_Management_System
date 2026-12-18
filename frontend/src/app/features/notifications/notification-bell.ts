import { DatePipe } from '@angular/common';
import { Component, DestroyRef, inject, output, signal } from '@angular/core';
import { Router } from '@angular/router';
import { ApiService } from '../../core/api.service';
import { TPipe } from '../../core/i18n/i18n';
import { Inbox, NotificationItem } from '../../core/legal-models';

/** Header bell: unread count, recent notifications, mark read. Polls politely; notifications carry no case detail. */
@Component({
  selector: 'lx-notification-bell',
  imports: [DatePipe, TPipe],
  template: `
    <div class="relative">
      <button class="lx-btn-ghost relative" type="button" (click)="toggle()" [attr.aria-expanded]="open()" aria-haspopup="true"
              [attr.aria-label]="'Notifications, ' + unread() + ' unread'">
        <svg width="20" height="20" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="1.8" aria-hidden="true"><path d="M6 8a6 6 0 1 1 12 0c0 7 3 8 3 8H3s3-1 3-8" /><path d="M10.3 21a1.9 1.9 0 0 0 3.4 0" /></svg>
        @if (unread() > 0) { <span class="absolute -right-0.5 -top-0.5 min-w-5 rounded-full bg-gold px-1 text-center text-xs font-semibold text-navy">{{ unread() > 99 ? '99+' : unread() }}</span> }
      </button>
      @if (open()) {
        <div class="absolute right-0 z-20 mt-2 w-80 rounded-xl border border-navy/10 bg-white shadow-lg" role="region" [attr.aria-label]="'Notifications' | t">
          <div class="flex items-center justify-between border-b border-navy/10 px-4 py-2">
            <h2 class="text-sm font-semibold text-navy">{{ 'Notifications' | t }}</h2>
            @if (unread() > 0) { <button class="text-xs text-navy underline" type="button" (click)="readAll()">{{ 'Mark all read' | t }}</button> }
          </div>
          <ul class="max-h-80 divide-y divide-navy/5 overflow-y-auto">
            @for (n of items(); track n.id) {
              <li>
                <button type="button" class="block w-full px-4 py-3 text-left text-sm hover:bg-soft" (click)="go(n)">
                  <span [class.font-semibold]="!n.read">{{ n.title }}</span>
                  <time class="block text-xs text-navy/70" [attr.datetime]="n.createdAt">{{ n.createdAt | date: 'medium' }}</time>
                </button>
              </li>
            } @empty { <li class="px-4 py-6 text-center text-sm text-navy/70">You are all caught up.</li> }
          </ul>
        </div>
      }
    </div>
  `,
})
export class NotificationBell {
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);
  protected readonly unread = signal(0);
  protected readonly items = signal<NotificationItem[]>([]);
  protected readonly open = signal(false);
  /** Lets a host page (the client portal) react to a click instead of navigating. */
  readonly picked = output<NotificationItem>();

  constructor() {
    this.refresh();
    const timer = setInterval(() => this.refresh(), 60_000);
    inject(DestroyRef).onDestroy(() => clearInterval(timer));
  }

  private refresh(): void {
    this.api.get<Inbox>('/notifications').subscribe({
      next: (i) => { this.unread.set(i.unread); this.items.set(i.items); },
      error: () => undefined,
    });
  }
  protected toggle(): void { this.open.set(!this.open()); if (this.open()) this.refresh(); }

  protected go(n: NotificationItem): void {
    this.open.set(false);
    if (!n.read) this.api.post(`/notifications/${n.id}/read`).subscribe(() => this.refresh());
    this.picked.emit(n);
    if (n.link) this.router.navigateByUrl(n.link);
  }
  protected readAll(): void { this.api.post('/notifications/read-all').subscribe(() => this.refresh()); }
}

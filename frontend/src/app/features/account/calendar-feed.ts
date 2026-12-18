import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';

interface Feed { active: boolean; createdAt: string | null; lastUsedAt: string | null }

/** A private link so a phone or Outlook can follow the person's own Lexora calendar. The secret is shown once. */
@Component({
  selector: 'lx-calendar-feed',
  imports: [DatePipe],
  template: `
    <div class="lx-card">
      <h2 class="text-lg font-semibold">Calendar on my phone</h2>
      <p class="mt-2 text-sm text-navy/70">Add your hearings, deadlines, meetings and tasks with a due date to the calendar on your phone or in Outlook. Your phone checks the link from time to time, so changes can take a while to show.</p>
      @if (error()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (link(); as l) {
        <div class="mt-3 rounded-lg border border-gold/50 bg-gold/10 p-3 text-sm" role="status">
          <p class="font-medium">Your calendar link. It is shown only now, so add it to your calendar app straight away.</p>
          <div class="mt-2 flex flex-wrap gap-2">
            <input class="lx-input min-w-0 flex-1" readonly aria-label="Calendar link" [value]="l" (focus)="$any($event.target).select()" />
            <button class="lx-btn-ghost" type="button" (click)="copy(l)">{{ copied() ? 'Copied' : 'Copy' }}</button>
          </div>
          <p class="mt-2 text-xs">Anyone who has this link can see your calendar. Do not share it. If it gets out, make a new link or turn it off.</p>
        </div>
      }
      @if (feed(); as f) {
        @if (f.active) {
          <p class="mt-3 text-sm">A link is active since {{ f.createdAt | date: 'd MMM y, HH:mm' }}@if (f.lastUsedAt) { . Last used {{ f.lastUsedAt | date: 'd MMM y, HH:mm' }} } @else { . Not used yet }.</p>
          <div class="mt-3 flex flex-wrap gap-2">
            <button class="lx-btn-ghost" type="button" (click)="make()">Make a new link</button>
            <button class="lx-btn-ghost" type="button" (click)="off()">Turn off</button>
          </div>
        } @else {
          <button class="lx-btn-primary mt-3" type="button" (click)="make()">Make my calendar link</button>
        }
      }
    </div>
  `,
})
export class CalendarFeed {
  private readonly api = inject(ApiService);
  protected readonly feed = signal<Feed | null>(null);
  protected readonly link = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly copied = signal(false);

  constructor() { this.load(); }

  private load(): void {
    this.api.get<Feed>('/calendar-feed').subscribe({ next: (f) => this.feed.set(f), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected make(): void {
    this.error.set(null);
    this.copied.set(false);
    this.api.post<{ token: string }>('/calendar-feed').subscribe({
      next: (r) => { this.link.set(`${window.location.origin}/api/v1/calendar-feed/${r.token}/lexora.ics`); this.load(); },
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected off(): void {
    this.error.set(null);
    this.api.delete('/calendar-feed').subscribe({
      next: () => { this.link.set(null); this.load(); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected copy(text: string): void {
    navigator.clipboard?.writeText(text).then(() => this.copied.set(true), () => this.copied.set(false));
  }
}

import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';

interface Entry { matterId: string; reference: string; clientName: string; rating: number; comment: string | null; at: string }
interface Summary { answered: number; average: number | null; skipped: number; recent: Entry[] }

/** What clients said after their matters closed. */
@Component({
  selector: 'lx-feedback-summary',
  imports: [DatePipe],
  template: `
    @if (error()) { <p class="mb-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
    @if (s(); as v) {
      <div class="lx-card flex flex-wrap items-center gap-6">
        <div><p class="text-3xl font-semibold text-navy">{{ v.average ?? '-' }}<span class="text-base font-normal text-navy/70"> / 5</span></p><p class="text-sm text-navy/70">average rating</p></div>
        <div><p class="text-3xl font-semibold text-navy">{{ v.answered }}</p><p class="text-sm text-navy/70">answered</p></div>
        <div><p class="text-3xl font-semibold text-navy">{{ v.skipped }}</p><p class="text-sm text-navy/70">skipped</p></div>
      </div>
      <ul class="mt-3 space-y-3">
        @for (e of v.recent; track e.matterId) {
          <li class="lx-card"><p class="font-medium text-navy">{{ e.rating }} / 5 <span class="text-sm font-normal text-navy/70">{{ e.clientName }} - {{ e.reference }} - {{ e.at | date: 'mediumDate' }}</span></p>
            @if (e.comment) { <p class="mt-1 text-sm">{{ e.comment }}</p> }</li>
        } @empty { <li class="lx-card text-center text-navy/70">No answers yet.</li> }
      </ul>
    }
  `,
})
export class FeedbackSummary {
  private readonly api = inject(ApiService);
  protected readonly s = signal<Summary | null>(null);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.api.get<Summary>('/portal-requests/feedback').subscribe({ next: (r) => this.s.set(r), error: (e) => this.error.set(errorMessage(e)) });
  }
}

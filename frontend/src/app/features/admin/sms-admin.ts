import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';
import { TPipe } from '../../core/i18n/i18n';

interface SmsCounts { enabled: boolean; sentToday: number; failedToday: number; cappedToday: number; held: number; dailyCap: number; clientDailyCap: number }

/** How many texts went to clients today, how many failed or were held back, and whether the feature is switched on. */
@Component({
  selector: 'lx-sms-admin',
  imports: [TPipe],
  template: `
    <section class="mx-auto max-w-3xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">{{ 'Text messages' | t }}</h1>
      <p class="text-navy/70">{{ 'Counts of the texts sent to clients today. Numbers and message text are never stored or shown.' | t }}</p>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (c(); as s) {
        <div class="lx-card mt-4">
          <span [class]="s.enabled ? 'lx-badge-ok' : 'lx-badge-warn'">{{ (s.enabled ? 'Texts are on' : 'Texts are off') | t }}</span>
          @if (!s.enabled) { <p class="mt-2 text-sm">{{ 'Switch on by setting SMS_CLIENT_ALERTS=true on the server. Nothing is sent until then.' | t }}</p> }
        </div>
        <dl class="mt-4 grid gap-3 sm:grid-cols-2">
          <div class="lx-card"><dt class="text-sm text-navy/70">{{ 'Sent today' | t }}</dt><dd class="text-3xl font-semibold text-navy" data-test="sent">{{ s.sentToday }}</dd>
            <p class="text-xs text-navy/70">{{ 'Daily limit for the firm' | t }}: {{ s.dailyCap }}</p></div>
          <div class="lx-card"><dt class="text-sm text-navy/70">{{ 'Failed today' | t }}</dt><dd class="text-3xl font-semibold text-navy" data-test="failed">{{ s.failedToday }}</dd></div>
          <div class="lx-card"><dt class="text-sm text-navy/70">{{ 'Held back by a limit today' | t }}</dt><dd class="text-3xl font-semibold text-navy" data-test="capped">{{ s.cappedToday }}</dd>
            <p class="text-xs text-navy/70">{{ 'Daily limit per client' | t }}: {{ s.clientDailyCap }}</p></div>
          <div class="lx-card"><dt class="text-sm text-navy/70">{{ 'Waiting for morning' | t }}</dt><dd class="text-3xl font-semibold text-navy" data-test="held">{{ s.held }}</dd>
            <p class="text-xs text-navy/70">{{ 'Texts go out between 07:00 and 20:00 Kigali time.' | t }}</p></div>
        </dl>
      } @else if (!error()) { <p class="mt-4 text-sm text-navy/70">{{ 'Loading...' | t }}</p> }
    </section>
  `,
})
export class SmsAdmin {
  private readonly api = inject(ApiService);
  protected readonly c = signal<SmsCounts | null>(null);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.api.get<SmsCounts>('/admin/sms').subscribe({ next: (s) => this.c.set(s), error: (e) => this.error.set(errorMessage(e)) });
  }
}

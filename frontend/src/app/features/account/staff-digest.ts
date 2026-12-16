import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';
import { I18n, TPipe } from '../../core/i18n/i18n';

interface Digest { email: boolean; sms: boolean; hasPhone: boolean }

/** The morning summary for staff: how many events, tasks due and overdue tasks they have today. Counts only. */
@Component({
  selector: 'lx-staff-digest',
  imports: [TPipe],
  template: `
    @if (d(); as v) {
      <div class="lx-card">
        <h2 class="text-lg font-semibold">{{ 'Morning summary' | t }}</h2>
        <p class="mt-2 text-sm text-navy/70">{{ 'Each weekday after 07:30 we tell you how many events, tasks due and overdue tasks you have. No names or matters are included, and nothing is sent on a day with nothing to report.' | t }}</p>
        @if (error()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
        @if (notice()) { <p class="mt-3 rounded-lg bg-success/10 p-3 text-sm" role="status">{{ notice() }}</p> }
        <label class="mt-3 flex items-center gap-3 text-sm"><input type="checkbox" [checked]="v.email" (change)="set('email', $any($event.target).checked)" /> {{ 'Send it by email' | t }}</label>
        <label class="mt-2 flex items-center gap-3 text-sm"><input type="checkbox" [checked]="v.sms" [disabled]="!v.hasPhone" (change)="set('sms', $any($event.target).checked)" /> {{ 'Also send it as a text to my phone' | t }}</label>
        @if (!v.hasPhone) { <p class="mt-1 text-xs text-navy/70">{{ 'Ask an administrator to add your phone number to your profile to get texts.' | t }}</p> }
        <button type="button" class="lx-btn-primary mt-3" [disabled]="busy()" (click)="save()">{{ 'Save' | t }}</button>
      </div>
    }
  `,
})
export class StaffDigest {
  private readonly api = inject(ApiService);
  private readonly i18n = inject(I18n);
  protected readonly d = signal<Digest | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly busy = signal(false);

  constructor() {
    this.api.get<Digest>('/account/digest').subscribe({ next: (v) => this.d.set(v), error: () => { /* not for this account: show nothing */ } });
  }

  protected set(field: 'email' | 'sms', on: boolean): void {
    this.notice.set(null);
    this.d.update((v) => (v ? { ...v, [field]: on } : v));
  }

  protected save(): void {
    const v = this.d();
    if (!v) return;
    this.error.set(null);
    this.busy.set(true);
    this.api.put<Digest>('/account/digest', { email: v.email, sms: v.sms }).subscribe({
      next: (r) => { this.busy.set(false); this.d.set(r); this.notice.set(this.i18n.t('Saved.')); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

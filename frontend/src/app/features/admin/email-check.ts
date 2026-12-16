import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';

interface EmailStatus { mode: 'SMTP' | 'DEV_LOG' | 'OFF' | 'UNKNOWN'; detail: string }
interface TestResult { delivered: boolean; detail: string }

const MODE_LABEL: Record<string, { text: string; badge: string }> = {
  SMTP: { text: 'Sending email', badge: 'lx-badge-ok' },
  DEV_LOG: { text: 'Development: printed in the console', badge: 'lx-badge-warn' },
  OFF: { text: 'Email is off', badge: 'lx-badge-bad' },
  UNKNOWN: { text: 'Unknown', badge: 'lx-badge-neutral' },
};

/** Shows how email is set up and sends a test message, so a delivery problem is visible straight away. */
@Component({
  selector: 'lx-email-check',
  imports: [ReactiveFormsModule],
  template: `
    <section class="mx-auto max-w-3xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">Email delivery</h1>
      <p class="text-navy/70">Invitations, password resets and reminders are sent by email. Send a test message to make sure it reaches an inbox.</p>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <div class="lx-card mt-4">
        <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/70">Current setup</h2>
        @if (status(); as s) {
          <p class="mt-2"><span [class]="label(s.mode).badge">{{ label(s.mode).text }}</span></p>
          <p class="mt-2 text-sm">{{ s.detail }}</p>
        } @else { <p class="mt-2 text-sm text-navy/70">Loading...</p> }
        <p class="mt-2 text-xs text-navy/70">The mail password is kept in the server's private configuration file and is never shown here.</p>
      </div>

      <form class="lx-card mt-4" [formGroup]="form" (ngSubmit)="send()" novalidate>
        <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/70">Send a test email</h2>
        <label class="lx-label mt-3" for="em-to">Send to</label>
        <input id="em-to" type="email" class="lx-input" formControlName="to" autocomplete="email" />
        <div class="mt-3"><button class="lx-btn-primary" type="submit" [disabled]="busy()">Send test email</button></div>
        @if (result(); as r) {
          <p class="mt-3 rounded-lg p-3 text-sm" [class]="r.delivered ? 'bg-success/10 text-success' : 'bg-danger/10 text-danger'" [attr.role]="r.delivered ? 'status' : 'alert'">
            <strong>{{ r.delivered ? 'Accepted.' : 'Not delivered.' }}</strong> {{ r.detail }}</p>
        }
      </form>
    </section>
  `,
})
export class EmailCheck {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly status = signal<EmailStatus | null>(null);
  protected readonly result = signal<TestResult | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly form = this.fb.group({ to: [this.auth.user()?.email ?? '', [Validators.required, Validators.email]] });

  constructor() {
    this.api.get<EmailStatus>('/admin/email').subscribe({ next: (s) => this.status.set(s), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected label(mode: string): { text: string; badge: string } { return MODE_LABEL[mode] ?? MODE_LABEL['UNKNOWN']; }

  protected send(): void {
    if (this.form.invalid) { this.error.set('Enter a valid email address.'); return; }
    this.error.set(null);
    this.result.set(null);
    this.busy.set(true);
    this.api.post<TestResult>('/admin/email/test', this.form.getRawValue()).subscribe({
      next: (r) => { this.busy.set(false); this.result.set(r); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

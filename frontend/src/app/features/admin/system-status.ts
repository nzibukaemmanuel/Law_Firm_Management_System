import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';

type State = 'OK' | 'WARN' | 'DOWN' | 'OFF';
interface Check { key: string; name: string; state: State; detail: string }
interface Status { overall: State; checks: Check[] }

const LABEL: Record<State, { text: string; badge: string }> = {
  OK: { text: 'Working', badge: 'lx-badge-ok' },
  WARN: { text: 'Needs attention', badge: 'lx-badge-warn' },
  DOWN: { text: 'Not working', badge: 'lx-badge-bad' },
  OFF: { text: 'Not in use', badge: 'lx-badge-neutral' },
};

/** One page that says whether the parts of the system are working. The same checks send the alert emails. */
@Component({
  selector: 'lx-system-status',
  template: `
    <section class="mx-auto max-w-3xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">System status</h1>
      <p class="text-navy/70">Whether the database, virus scanner, storage, email and Office previews are working. Administrators are emailed when something goes wrong and again when it is fixed.</p>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <div class="lx-card mt-4">
        <div class="flex items-center justify-between gap-3">
          @if (status(); as s) {
            <p class="text-lg font-semibold text-navy" role="status">
              {{ s.overall === 'OK' ? 'Everything is working' : s.overall === 'WARN' ? 'Something needs attention' : 'Something is not working' }}
              <span class="ml-2" [class]="label(s.overall).badge">{{ label(s.overall).text }}</span>
            </p>
          } @else { <p class="text-sm text-navy/70">Checking...</p> }
          <button class="lx-btn-ghost" type="button" [disabled]="busy()" (click)="load()">Check again</button>
        </div>
        @if (status(); as s) {
          <ul class="mt-4 divide-y divide-navy/10">
            @for (c of s.checks; track c.key) {
              <li class="flex items-start justify-between gap-4 py-3">
                <div><p class="font-medium text-navy">{{ c.name }}</p><p class="text-sm text-navy/70">{{ c.detail }}</p></div>
                <span class="shrink-0" [class]="label(c.state).badge">{{ label(c.state).text }}</span>
              </li>
            }
          </ul>
        }
      </div>
      <p class="mt-3 text-xs text-navy/70">If the whole application is down it cannot email anyone. Ask your server administrator to run the outside check (scripts/monitor.sh) every 5 minutes.</p>
    </section>
  `,
})
export class SystemStatus {
  private readonly api = inject(ApiService);
  protected readonly status = signal<Status | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly label = (s: State) => LABEL[s] ?? LABEL.OFF;

  constructor() { this.load(); }

  protected load(): void {
    this.busy.set(true);
    this.error.set(null);
    this.api.get<Status>('/admin/status').subscribe({
      next: (s) => { this.status.set(s); this.busy.set(false); },
      error: (e) => { this.error.set(errorMessage(e)); this.busy.set(false); },
    });
  }
}

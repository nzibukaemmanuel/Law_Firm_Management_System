import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';
import { I18n, TPipe } from '../../core/i18n/i18n';
import { PortalSms } from './portal-sms';

interface Prefs { messages: boolean; documents: boolean; appointments: boolean; invoices: boolean; language: string }
type Group = 'messages' | 'documents' | 'appointments' | 'invoices';
const GROUPS: [Group, string, string][] = [
  ['messages', 'Messages', 'A new message from your law firm'],
  ['documents', 'Documents and requests', 'A document to send or accept, or a reply to something you sent'],
  ['appointments', 'Appointments', 'An answer about an appointment you asked for'],
  ['invoices', 'Invoices and payments', 'A new invoice, or an answer about a payment you reported'],
];

/** Which emails the client gets. The emails say only that something is waiting; the detail stays behind the sign-in. */
@Component({
  selector: 'lx-portal-alerts',
  imports: [TPipe, PortalSms],
  template: `
    <div class="lx-card mt-4 max-w-xl">
      <h2 class="text-lg font-semibold">{{ 'Email notifications' | t }}</h2>
      <p class="mt-1 text-sm text-navy/70">{{ 'We email you when something is waiting. The email never contains details: sign in to see them. It is sent in the language you are using now.' | t }}</p>
      @if (error()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (saved()) { <p class="mt-3 rounded-lg bg-success/10 p-3 text-sm" role="status">{{ 'Saved.' | t }}</p> }
      @if (prefs(); as p) {
        <ul class="mt-3 divide-y divide-navy/5">
          @for (g of groups; track g[0]) {
            <li class="py-2"><label class="flex items-start gap-3 text-sm">
              <input type="checkbox" class="mt-1" [checked]="p[g[0]]" (change)="toggle(g[0], $any($event.target).checked)" />
              <span><span class="font-medium">{{ g[1] | t }}</span><span class="block text-xs text-navy/70">{{ g[2] | t }}</span></span></label></li>
          }
        </ul>
        <button type="button" class="lx-btn-primary mt-3" [disabled]="busy()" (click)="save()">{{ 'Save' | t }}</button>
      }
    </div>
    <lx-portal-sms />
  `,
})
export class PortalAlerts {
  private readonly api = inject(ApiService);
  private readonly i18n = inject(I18n);
  protected readonly groups = GROUPS;
  protected readonly prefs = signal<Prefs | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly saved = signal(false);
  protected readonly busy = signal(false);

  constructor() {
    this.api.get<Prefs>('/portal/alert-preferences').subscribe({ next: (p) => this.prefs.set(p), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected toggle(g: Group, on: boolean): void {
    this.saved.set(false);
    this.prefs.update((p) => (p ? { ...p, [g]: on } : p));
  }

  protected save(): void {
    const p = this.prefs();
    if (!p) return;
    this.busy.set(true);
    this.error.set(null);
    this.api.put<Prefs>('/portal/alert-preferences', { ...p, language: this.i18n.lang() }).subscribe({
      next: (r) => { this.busy.set(false); this.prefs.set(r); this.saved.set(true); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

import { DatePipe } from '@angular/common';
import { Component, computed, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { CONSENT_METHODS, CONSENT_PURPOSES, ConsentView, DataRequestItem, REQUEST_TYPES, pretty } from '../../core/legal-models';
import { LxSelect } from '../../core/ui/lx-select';

/** Consent position, consent history and data-subject requests for one client. */
@Component({
  selector: 'lx-client-privacy',
  imports: [LxSelect, ReactiveFormsModule, DatePipe],
  template: `
    <div class="lx-card mt-4">
      <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/60">Consent and privacy</h2>
      @if (error()) { <p class="mt-2 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      <ul class="mt-3 divide-y divide-navy/5 text-sm">
        @for (c of view()?.current ?? []; track c.purpose) {
          <li class="flex items-center justify-between py-2"><span>{{ pretty(c.purpose) }}</span>
            <span [class]="c.granted === true ? 'lx-badge-ok' : c.granted === false ? 'lx-badge-bad' : 'lx-badge-neutral'">{{ c.granted === true ? 'Granted' : c.granted === false ? 'Withdrawn' : 'Not recorded' }}</span></li>
        }
      </ul>
      @if (canWrite()) {
        <form [formGroup]="consentForm" (ngSubmit)="record()" class="mt-3 grid gap-2 sm:grid-cols-[1fr_8rem_9rem_auto]" novalidate>
          <div><label class="lx-label" for="cn-p">Purpose</label><select id="cn-p" class="lx-input" formControlName="purpose">@for (p of purposes; track p) { <option [value]="p">{{ pretty(p) }}</option> }</select></div>
          <div><label class="lx-label" for="cn-g">Decision</label><select id="cn-g" class="lx-input" formControlName="granted"><option value="true">Granted</option><option value="false">Withdrawn</option></select></div>
          <div><label class="lx-label" for="cn-m">How</label><select id="cn-m" class="lx-input" formControlName="method">@for (m of methods; track m) { <option [value]="m">{{ pretty(m) }}</option> }</select></div>
          <div class="self-end"><button class="lx-btn-ghost" type="submit">Record</button></div>
        </form>
      }
      @if ((view()?.history ?? []).length) {
        <details class="mt-3 text-sm"><summary class="cursor-pointer text-navy/70">History ({{ view()!.history.length }})</summary>
          <ul class="mt-2 space-y-1">@for (h of view()!.history; track h.id) { <li>{{ h.recordedAt | date: 'medium' }} - {{ pretty(h.purpose) }} {{ h.granted ? 'granted' : 'withdrawn' }} ({{ pretty(h.method) }}) by {{ h.recordedBy }}</li> }</ul></details>
      }
      <h3 class="mt-5 text-xs font-semibold uppercase tracking-wide text-navy/60">Data-subject requests</h3>
      <ul class="mt-2 divide-y divide-navy/5 text-sm">
        @for (r of requests(); track r.id) { <li class="py-2">{{ pretty(r.requestType) }} - <span class="text-navy/60">due {{ r.dueDate | date: 'mediumDate' }}</span> - {{ pretty(r.status) }}<span class="block text-navy/70">{{ r.details }}</span></li>
        } @empty { <li class="py-2 text-navy/60">None.</li> }
      </ul>
      @if (canWrite()) {
        <form [formGroup]="requestForm" (ngSubmit)="open()" class="mt-3 grid gap-2 sm:grid-cols-[9rem_1fr_auto]" novalidate>
          <div><label class="lx-label" for="rq-t">Type</label><select id="rq-t" class="lx-input" formControlName="requestType">@for (t of types; track t) { <option [value]="t">{{ pretty(t) }}</option> }</select></div>
          <div><label class="lx-label" for="rq-d">What the client asked for</label><input id="rq-d" class="lx-input" formControlName="details" /></div>
          <div class="self-end"><button class="lx-btn-ghost" type="submit">Log request</button></div>
        </form>
      }
    </div>
  `,
})
export class ClientPrivacy {
  readonly clientId = input.required<string>();
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly purposes = CONSENT_PURPOSES;
  protected readonly methods = CONSENT_METHODS;
  protected readonly types = REQUEST_TYPES;
  protected readonly view = signal<ConsentView | null>(null);
  protected readonly requests = signal<DataRequestItem[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly canWrite = computed(() => this.auth.hasAny(['CLIENT_WRITE']));
  protected readonly consentForm = this.fb.group({ purpose: ['SERVICE_DELIVERY'], granted: ['true'], method: ['ENGAGEMENT_LETTER'] });
  protected readonly requestForm = this.fb.group({ requestType: ['ACCESS'], details: ['', Validators.required] });

  constructor() { queueMicrotask(() => this.load()); }

  private load(): void {
    const base = `/clients/${this.clientId()}`;
    this.api.get<ConsentView>(`${base}/consent`).subscribe({ next: (v) => this.view.set(v), error: (e) => this.error.set(errorMessage(e)) });
    this.api.get<DataRequestItem[]>(`${base}/data-requests`).subscribe({ next: (r) => this.requests.set(r), error: () => undefined });
  }
  protected record(): void {
    const v = this.consentForm.getRawValue();
    this.api.post<ConsentView>(`/clients/${this.clientId()}/consent`, { purpose: v.purpose, granted: v.granted === 'true', method: v.method }).subscribe({
      next: (r) => { this.view.set(r); this.error.set(null); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }
  protected open(): void {
    if (this.requestForm.invalid) return;
    this.api.post(`/clients/${this.clientId()}/data-requests`, this.requestForm.getRawValue()).subscribe({
      next: () => { this.requestForm.patchValue({ details: '' }); this.error.set(null); this.load(); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }
}

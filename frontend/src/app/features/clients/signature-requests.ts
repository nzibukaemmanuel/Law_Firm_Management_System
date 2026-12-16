import { DatePipe } from '@angular/common';
import { Component, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';

interface SigRequest {
  id: string; documentTitle: string; versionNo: number; message: string | null; status: 'PENDING' | 'SIGNED' | 'DECLINED' | 'CANCELLED';
  createdAt: string; signedName: string | null; signedAt: string | null; declineReason: string | null; sha256: string;
}
interface Candidate { id: string; title: string; matterReference: string | null }

const BADGE: Record<string, string> = { PENDING: 'lx-badge-warn', SIGNED: 'lx-badge-ok', DECLINED: 'lx-badge-neutral', CANCELLED: 'lx-badge-neutral' };
const LABEL: Record<string, string> = { PENDING: 'Waiting for the client', SIGNED: 'Accepted', DECLINED: 'Declined', CANCELLED: 'Cancelled' };

/** Ask the client to accept a document online, and see who accepted what and when. */
@Component({
  selector: 'lx-signature-requests',
  imports: [ReactiveFormsModule, DatePipe],
  template: `
    <div class="lx-card mt-4">
      <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/70">Documents to accept online</h2>
      <p class="mt-1 text-xs text-navy/70">The client reads the document in their portal, types their name and confirms. We keep the name, time, address and a checksum of the version. This is a simple acceptance, not a qualified electronic signature.</p>
      @if (error()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      <form [formGroup]="form" (ngSubmit)="create()" class="mt-3 grid gap-2 sm:grid-cols-[1fr_auto]" novalidate>
        <select class="lx-input" formControlName="documentId" aria-label="Document to send">
          <option value="">Choose a document shared with the client</option>
          @for (c of candidates(); track c.id) { <option [value]="c.id">{{ c.title }}{{ c.matterReference ? ' (' + c.matterReference + ')' : '' }}</option> }
        </select>
        <button class="lx-btn-primary" type="submit" [disabled]="busy()">Ask them to accept</button>
        <input class="lx-input sm:col-span-2" formControlName="message" maxlength="500" placeholder="Note to the client (optional)" aria-label="Note to the client" />
      </form>
      <ul class="mt-3 divide-y divide-navy/5 text-sm">
        @for (r of items(); track r.id) {
          <li class="flex flex-wrap items-center justify-between gap-2 py-2">
            <span><span class="font-medium">{{ r.documentTitle }}</span> <span class="text-xs text-navy/70">version {{ r.versionNo }}</span>
              <span class="block text-xs text-navy/70">Sent {{ r.createdAt | date: 'mediumDate' }}
                @if (r.status === 'SIGNED') { - accepted by {{ r.signedName }} on {{ r.signedAt | date: 'medium' }} (checksum {{ r.sha256.slice(0, 12) }}) }
                @if (r.status === 'DECLINED' && r.declineReason) { - reason: {{ r.declineReason }} }</span></span>
            <span class="flex items-center gap-2"><span [class]="badge(r.status)">{{ label(r.status) }}</span>
              @if (r.status === 'PENDING') { <button type="button" class="text-xs underline" (click)="cancel(r)">Cancel</button> }</span>
          </li>
        } @empty { <li class="py-2 text-navy/70">No documents have been sent for acceptance.</li> }
      </ul>
    </div>
  `,
})
export class SignatureRequests {
  readonly clientId = input.required<string>();
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly items = signal<SigRequest[]>([]);
  protected readonly candidates = signal<Candidate[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly form = this.fb.group({ documentId: ['', Validators.required], message: [''] });
  protected readonly badge = (s: string) => BADGE[s] ?? 'lx-badge-neutral';
  protected readonly label = (s: string) => LABEL[s] ?? s;

  constructor() { queueMicrotask(() => this.load()); }

  private load(): void {
    const base = `/clients/${this.clientId()}/signature-requests`;
    this.api.get<SigRequest[]>(base).subscribe({ next: (r) => this.items.set(r), error: (e) => this.error.set(errorMessage(e)) });
    this.api.get<Candidate[]>(`${base}/candidates`).subscribe({ next: (r) => this.candidates.set(r), error: () => undefined });
  }

  protected create(): void {
    if (this.form.invalid) { this.error.set('Choose a document first.'); return; }
    this.busy.set(true);
    this.error.set(null);
    const v = this.form.getRawValue();
    this.api.post(`/clients/${this.clientId()}/signature-requests`, { documentId: v.documentId, message: v.message.trim() || null }).subscribe({
      next: () => { this.busy.set(false); this.form.reset({ documentId: '', message: '' }); this.load(); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected cancel(r: SigRequest): void {
    this.api.post(`/clients/${this.clientId()}/signature-requests/${r.id}/cancel`, {}).subscribe({ next: () => this.load(), error: (e) => this.error.set(errorMessage(e)) });
  }
}

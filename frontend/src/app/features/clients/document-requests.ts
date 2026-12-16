import { DatePipe } from '@angular/common';
import { Component, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { pretty } from '../../core/legal-models';

interface DocRequest {
  id: string; title: string; description: string | null; dueDate: string | null; status: 'OPEN' | 'SUBMITTED' | 'FULFILLED' | 'CANCELLED';
  overdue: boolean; matterReference: string | null; requestedBy: string | null; createdAt: string;
}

const BADGE: Record<string, string> = { OPEN: 'lx-badge-warn', SUBMITTED: 'lx-badge-warn', FULFILLED: 'lx-badge-ok', CANCELLED: 'lx-badge-neutral' };
const LABEL: Record<string, string> = { OPEN: 'Waiting for the client', SUBMITTED: 'Sent, needs review', FULFILLED: 'Received', CANCELLED: 'Cancelled' };

/** Documents the firm has asked this client for. The client sees them as a to-do list in the portal. */
@Component({
  selector: 'lx-document-requests',
  imports: [ReactiveFormsModule, DatePipe],
  template: `
    <div class="lx-card mt-4">
      <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/70">Documents we asked for</h2>
      @if (error()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      <form [formGroup]="form" (ngSubmit)="create()" class="mt-3 grid gap-2 sm:grid-cols-[1fr_10rem_auto]" novalidate>
        <input class="lx-input" formControlName="title" maxlength="150" placeholder="For example: Copy of the title deed" aria-label="Document we need" />
        <input class="lx-input" type="date" formControlName="dueDate" aria-label="Needed by (optional)" />
        <button class="lx-btn-primary" type="submit" [disabled]="busy()">Ask for it</button>
        <input class="lx-input sm:col-span-3" formControlName="description" maxlength="500" placeholder="Anything that helps the client, for example: a phone photo is fine" aria-label="Details (optional)" />
      </form>
      <ul class="mt-3 divide-y divide-navy/5 text-sm">
        @for (r of items(); track r.id) {
          <li class="flex flex-wrap items-center justify-between gap-2 py-2">
            <span><span class="font-medium">{{ r.title }}</span>
              <span class="block text-xs text-navy/70">Asked {{ r.createdAt | date: 'mediumDate' }}@if (r.dueDate) { - needed by {{ r.dueDate | date: 'mediumDate' }} }@if (r.overdue) { <strong class="text-danger"> - overdue</strong> }</span></span>
            <span class="flex items-center gap-2"><span [class]="badge(r.status)">{{ label(r.status) }}</span>
              @if (r.status === 'OPEN' || r.status === 'SUBMITTED') { <button type="button" class="text-xs underline" (click)="cancel(r)">Cancel</button> }</span>
          </li>
        } @empty { <li class="py-2 text-navy/70">You have not asked this client for any documents.</li> }
      </ul>
    </div>
  `,
})
export class DocumentRequests {
  readonly clientId = input.required<string>();
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly items = signal<DocRequest[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly form = this.fb.group({ title: ['', [Validators.required, Validators.maxLength(150)]], dueDate: [''], description: [''] });
  protected readonly badge = (s: string) => BADGE[s] ?? 'lx-badge-neutral';
  protected readonly label = (s: string) => LABEL[s] ?? s;

  constructor() { queueMicrotask(() => this.load()); }

  private load(): void {
    this.api.get<DocRequest[]>(`/clients/${this.clientId()}/document-requests`).subscribe({ next: (r) => this.items.set(r), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected create(): void {
    if (this.form.invalid) { this.error.set('Say which document you need.'); return; }
    const v = this.form.getRawValue();
    this.busy.set(true);
    this.error.set(null);
    this.api.post<DocRequest>(`/clients/${this.clientId()}/document-requests`, {
      title: v.title.trim(), description: v.description.trim() || null, dueDate: v.dueDate || null,
    }).subscribe({
      next: () => { this.busy.set(false); this.form.reset({ title: '', dueDate: '', description: '' }); this.load(); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected cancel(r: DocRequest): void {
    this.api.post(`/clients/${this.clientId()}/document-requests/${r.id}/cancel`, {}).subscribe({ next: () => this.load(), error: (e) => this.error.set(errorMessage(e)) });
  }
}

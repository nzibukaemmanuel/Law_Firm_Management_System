import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { AppointmentItem, UploadItem } from '../../core/legal-models';
import { Modal } from '../../core/ui/modal';
import { FeedbackSummary } from './feedback-summary';
import { ContactCard } from './contact-card';
import { PaymentClaims } from './payment-claims';
import { ContactChanges } from './contact-changes';

type Tab = 'uploads' | 'appointments' | 'payments' | 'card' | 'feedback' | 'contact';
type Action = { kind: 'accept' | 'reject'; item: UploadItem } | { kind: 'confirm' | 'decline'; item: AppointmentItem };

/** What clients have sent: documents waiting to be accepted into the file, and appointment requests. */
@Component({
  selector: 'lx-portal-requests',
  imports: [DatePipe, ReactiveFormsModule, Modal, PaymentClaims, ContactCard, FeedbackSummary, ContactChanges],
  template: `
    <section class="mx-auto max-w-5xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">Client requests</h1>
      <p class="text-navy/70">Documents and appointment requests from the client portal. Nothing is added to a file or the calendar until you accept it.</p>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      <div class="mt-5 flex flex-wrap gap-2" role="tablist" aria-label="Request types">
        @if (canManage) {
          <button type="button" role="tab" [attr.aria-selected]="tab() === 'uploads'" [class]="tab() === 'uploads' ? 'lx-btn-primary' : 'lx-btn-ghost'" (click)="open('uploads')">Documents ({{ uploads().length }})</button>
          <button type="button" role="tab" [attr.aria-selected]="tab() === 'appointments'" [class]="tab() === 'appointments' ? 'lx-btn-primary' : 'lx-btn-ghost'" (click)="open('appointments')">Appointments ({{ appointments().length }})</button>
        }
        @if (canConfirmPayments) {
          <button type="button" role="tab" [attr.aria-selected]="tab() === 'payments'" [class]="tab() === 'payments' ? 'lx-btn-primary' : 'lx-btn-ghost'" (click)="tab.set('payments')">Payments</button>
        }
        @if (canManage) {
          <button type="button" role="tab" [attr.aria-selected]="tab() === 'card'" [class]="tab() === 'card' ? 'lx-btn-primary' : 'lx-btn-ghost'" (click)="tab.set('card')">Contact card</button>
          <button type="button" role="tab" [attr.aria-selected]="tab() === 'feedback'" [class]="tab() === 'feedback' ? 'lx-btn-primary' : 'lx-btn-ghost'" (click)="tab.set('feedback')">Client feedback</button>
          <button type="button" role="tab" [attr.aria-selected]="tab() === 'contact'" [class]="tab() === 'contact' ? 'lx-btn-primary' : 'lx-btn-ghost'" (click)="tab.set('contact')">Contact details</button>
        }
      </div>

      <div class="mt-4" role="tabpanel">
        @if (tab() === 'uploads') {
          <ul class="space-y-3">
            @for (u of uploads(); track u.id) {
              <li class="lx-card flex flex-wrap items-center justify-between gap-3">
                <div><p class="font-medium text-navy">{{ u.filename }} <span class="text-sm font-normal text-navy/70">{{ size(u.sizeBytes) }}</span></p>
                  <p class="text-sm text-navy/70">{{ u.clientName }}{{ u.matterReference ? ' - ' + u.matterReference : '' }} - {{ u.createdAt | date: 'medium' }}</p>
                  @if (u.note) { <p class="mt-1 text-sm">Note: {{ u.note }}</p> }</div>
                <div class="flex gap-2"><button class="lx-btn-ghost" type="button" (click)="begin('reject', u)">Reject</button><button class="lx-btn-primary" type="button" (click)="begin('accept', u)">Accept</button></div>
              </li>
            } @empty { <li class="lx-card text-center text-navy/70">No documents are waiting.</li> }
          </ul>
        } @else if (tab() === 'payments') {
          <lx-payment-claims />
        } @else if (tab() === 'card') {
          <lx-contact-card />
        } @else if (tab() === 'contact') {
          <lx-contact-changes />
        } @else if (tab() === 'feedback') {
          <lx-feedback-summary />
        } @else {
          <ul class="space-y-3">
            @for (a of appointments(); track a.id) {
              <li class="lx-card flex flex-wrap items-center justify-between gap-3">
                <div><p class="font-medium text-navy">{{ a.topic }}</p>
                  <p class="text-sm text-navy/70">{{ a.clientName }}{{ a.matterReference ? ' - ' + a.matterReference : '' }} - wants {{ a.preferredStart | date: 'medium' }} for {{ a.durationMinutes }} minutes</p>
                  @if (a.note) { <p class="mt-1 text-sm">{{ a.note }}</p> }</div>
                <div class="flex gap-2"><button class="lx-btn-ghost" type="button" (click)="begin('decline', a)">Decline</button><button class="lx-btn-primary" type="button" (click)="begin('confirm', a)">Confirm</button></div>
              </li>
            } @empty { <li class="lx-card text-center text-navy/70">No appointment requests are waiting.</li> }
          </ul>
        }
      </div>
    </section>

    @if (action(); as a) {
      <lx-modal [heading]="heading(a)" (closed)="action.set(null)">
        <form [formGroup]="form" class="space-y-3" (ngSubmit)="submit()" novalidate>
          @switch (a.kind) {
            @case ('accept') {
              <div><label class="lx-label" for="rq-t">Title</label><input id="rq-t" class="lx-input" formControlName="title" maxlength="250" /></div>
              <label class="flex items-center gap-2 text-sm"><input type="checkbox" formControlName="shared" /> Show it to the client in their portal</label>
              <p class="text-xs text-navy/70">It is filed under {{ $any(a.item).matterReference || 'the client, with no matter' }}.</p>
            }
            @case ('confirm') {
              <div><label class="lx-label" for="rq-s">Date and time</label><input id="rq-s" type="datetime-local" class="lx-input" formControlName="start" /></div>
              <div><label class="lx-label" for="rq-l">Location</label><input id="rq-l" class="lx-input" formControlName="location" maxlength="250" /></div>
              <div><label class="lx-label" for="rq-n">Note to the client (optional)</label><input id="rq-n" class="lx-input" formControlName="note" maxlength="500" /></div>
            }
            @default {
              <div><label class="lx-label" for="rq-r">Reason (the client will see this)</label><textarea id="rq-r" rows="3" class="lx-input" formControlName="reason" maxlength="500"></textarea></div>
            }
          }
          @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="action.set(null)">Cancel</button><button class="lx-btn-primary" type="submit" [disabled]="busy()">Save</button></div>
        </form>
      </lx-modal>
    }
  `,
})
export class PortalRequestsPage {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly auth = inject(AuthService);
  /** Documents, appointments and the rest need PORTAL_MANAGE; confirming a client's payment needs PAYMENT_RECORD (the accountant). */
  protected readonly canManage = this.auth.hasAny(['PORTAL_MANAGE']);
  protected readonly canConfirmPayments = this.auth.hasAny(['PAYMENT_RECORD']);
  protected readonly tab = signal<Tab>(this.canManage ? 'uploads' : 'payments');
  protected readonly uploads = signal<UploadItem[]>([]);
  protected readonly appointments = signal<AppointmentItem[]>([]);
  protected readonly action = signal<Action | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly form = this.fb.group({ title: [''], shared: [true], start: [''], location: [''], note: [''], reason: [''] });

  constructor() { this.load(); }

  private load(): void {
    if (!this.canManage) return; // finance staff only see payments
    const fail = (e: unknown) => this.error.set(errorMessage(e));
    this.api.get<UploadItem[]>('/portal-requests/uploads').subscribe({ next: (l) => this.uploads.set(l), error: fail });
    this.api.get<AppointmentItem[]>('/portal-requests/appointments').subscribe({ next: (l) => this.appointments.set(l), error: fail });
  }

  protected open(t: Tab): void { this.tab.set(t); }
  protected size(b: number): string { return b < 1024 * 1024 ? `${Math.max(1, Math.round(b / 1024))} KB` : `${(b / 1024 / 1024).toFixed(1)} MB`; }

  protected heading(a: Action): string {
    return { accept: 'Accept document', reject: 'Reject document', confirm: 'Confirm appointment', decline: 'Decline appointment' }[a.kind];
  }

  protected begin(kind: 'accept' | 'reject', item: UploadItem): void;
  protected begin(kind: 'confirm' | 'decline', item: AppointmentItem): void;
  protected begin(kind: Action['kind'], item: UploadItem | AppointmentItem): void {
    this.form.reset({ title: 'filename' in item ? item.filename : '', shared: true, start: 'preferredStart' in item ? this.local(item.preferredStart) : '', location: '', note: '', reason: '' });
    this.formError.set(null);
    this.action.set({ kind, item } as Action);
  }

  /** The value a datetime-local input expects, in the browser's own time zone. */
  private local(iso: string): string {
    const d = new Date(iso);
    const p = (n: number) => String(n).padStart(2, '0');
    return `${d.getFullYear()}-${p(d.getMonth() + 1)}-${p(d.getDate())}T${p(d.getHours())}:${p(d.getMinutes())}`;
  }

  protected submit(): void {
    const a = this.action();
    if (!a) return;
    const v = this.form.getRawValue();
    let path: string;
    let body: unknown;
    switch (a.kind) {
      case 'accept': path = `/portal-requests/uploads/${a.item.id}/accept`; body = { title: v.title.trim() || null, sharedWithClient: v.shared }; break;
      case 'reject': path = `/portal-requests/uploads/${a.item.id}/reject`; body = { reason: v.reason.trim() }; break;
      case 'confirm': path = `/portal-requests/appointments/${a.item.id}/confirm`;
        body = { startsAt: v.start ? new Date(v.start).toISOString() : null, location: v.location.trim() || null, responseNote: v.note.trim() || null }; break;
      default: path = `/portal-requests/appointments/${a.item.id}/decline`; body = { reason: v.reason.trim() };
    }
    if ((a.kind === 'reject' || a.kind === 'decline') && !v.reason.trim()) { this.formError.set('Give a reason.'); return; }
    this.busy.set(true);
    this.api.post(path, body).subscribe({
      next: () => { this.busy.set(false); this.action.set(null); this.load(); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }
}

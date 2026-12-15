import { Component, computed, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { ClientPaging } from '../../core/ui/client-paging';
import { TableSearch } from '../../core/ui/table-search';
import { Modal } from '../../core/ui/modal';
import { Pager } from '../../core/ui/pager';
import { RowAction, RowMenu } from '../../core/ui/row-menu';
import { LxSelect } from '../../core/ui/lx-select';

interface Balance { code: string; name: string; entitlement: number | null; used: number; pending: number; remaining: number | null }
interface LeaveType { code: string; name: string; active: boolean }
interface LeaveRequest {
  id: string; userId: string; userName: string; type: string; typeName: string; startDate: string; endDate: string;
  days: number; reason: string | null; status: string; decisionNote: string | null; decidedByName: string | null;
}

@Component({
  selector: 'lx-leave',
  imports: [TableSearch, LxSelect, Pager, RowMenu, ReactiveFormsModule, DatePipe, Modal],
  template: `
    <section class="mx-auto max-w-7xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Leave</h1>
          <p class="text-navy/70">Request time off and follow its approval. Days are working days (Monday to Friday, not counting public holidays).</p></div>
        <button class="lx-btn-primary" type="button" (click)="creating.set(true)">Request leave</button>
      </div>
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <h2 class="mt-6 text-sm font-semibold uppercase tracking-wide text-gold-dark">Your balance, {{ year }}</h2>
      <div class="mt-2 grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
        @for (b of balances(); track b.code) {
          <div class="lx-card">
            <p class="text-sm text-navy/70">{{ b.name }}</p>
            <p class="mt-1 text-2xl font-semibold">{{ b.remaining === null ? 'No limit' : b.remaining + ' left' }}</p>
            <p class="text-xs text-navy/70">{{ b.used }} taken, {{ b.pending }} awaiting approval{{ b.entitlement === null ? '' : ' of ' + b.entitlement }}</p>
          </div>
        }
      </div>

      @if (canApprove()) {
        <h2 class="mt-8 text-sm font-semibold uppercase tracking-wide text-gold-dark">Waiting for your decision</h2>
        <lx-table-search [paging]="pendingPaging" />
        <div class="lx-card mt-2 overflow-x-auto p-0">
          <table class="lx-table">
            <thead><tr><th class="p-3">Person</th><th class="p-3">Type</th><th class="p-3">Dates</th><th class="p-3">Days</th><th class="p-3"><span class="sr-only">Actions</span></th></tr></thead>
            <tbody>
              @for (r of pendingPaging.rows(); track r.id) {
                <tr class="border-t border-navy/10">
                  <td class="lx-wrap p-3">{{ r.userName }}@if (r.reason) { <span class="block text-xs text-navy/70">{{ r.reason }}</span> }</td>
                  <td class="p-3">{{ r.typeName }}</td>
                  <td class="p-3">{{ r.startDate | date: 'mediumDate' }} to {{ r.endDate | date: 'mediumDate' }}</td>
                  <td class="p-3">{{ r.days }}</td>
                  <td class="lx-actions">
                    @if (r.userId !== me()?.id) {
                      <lx-row-menu [actions]="decisionActions" [label]="'Decide on request from ' + r.userName" (selected)="decide(r, $event)" />
                    } @else { <span class="text-xs text-navy/70">Another approver decides yours</span> }
                  </td>
                </tr>
              } @empty { <tr><td class="p-6 text-center text-navy/70" colspan="5">Nothing is waiting.</td></tr> }
            </tbody>
          </table>
        <lx-pager [page]="pendingPaging.page()" [size]="pendingPaging.size()" [total]="pendingPaging.total()" (pageChange)="pendingPaging.goto($event)" (sizeChange)="pendingPaging.setSize($event)" />
        </div>
      }

      <h2 class="mt-8 text-sm font-semibold uppercase tracking-wide text-gold-dark">Your requests</h2>
      <lx-table-search [paging]="minePaging" />
      <div class="lx-card mt-2 overflow-x-auto p-0">
        <table class="lx-table">
          <thead><tr><th class="p-3">Type</th><th class="p-3">Dates</th><th class="p-3">Days</th><th class="p-3">Status</th><th class="p-3"><span class="sr-only">Actions</span></th></tr></thead>
          <tbody>
            @for (r of minePaging.rows(); track r.id) {
              <tr class="border-t border-navy/10">
                <td class="p-3">{{ r.typeName }}</td>
                <td class="p-3">{{ r.startDate | date: 'mediumDate' }} to {{ r.endDate | date: 'mediumDate' }}</td>
                <td class="p-3">{{ r.days }}</td>
                <td class="p-3"><span [class]="badge(r.status)">{{ r.status }}</span>
                  @if (r.decisionNote) { <span class="block text-xs text-navy/70">{{ r.decisionNote }}</span> }</td>
                <td class="lx-actions">
                  @if (r.status === 'PENDING' || r.status === 'APPROVED') { <lx-row-menu [actions]="ownActions" [label]="'Actions for ' + r.typeName" (selected)="cancel(r)" /> }
                </td>
              </tr>
            } @empty { <tr><td class="p-6 text-center text-navy/70" colspan="5">No leave requested yet.</td></tr> }
          </tbody>
        </table>
        <lx-pager [page]="minePaging.page()" [size]="minePaging.size()" [total]="minePaging.total()" (pageChange)="minePaging.goto($event)" (sizeChange)="minePaging.setSize($event)" />
        </div>
    </section>

    @if (creating()) {
      <lx-modal heading="Request leave" (closed)="creating.set(false)">
        <form [formGroup]="form" (ngSubmit)="submit()" class="space-y-4" novalidate>
          <div><label class="lx-label" for="lt">Type</label>
            <select id="lt" class="lx-input" formControlName="type">@for (t of types(); track t.code) { <option [value]="t.code">{{ t.name }}</option> }</select></div>
          <div class="grid gap-3 sm:grid-cols-2">
            <div><label class="lx-label" for="ls">From</label><input id="ls" class="lx-input" type="date" formControlName="startDate" /></div>
            <div><label class="lx-label" for="le">To</label><input id="le" class="lx-input" type="date" formControlName="endDate" /></div>
          </div>
          <div><label class="lx-label" for="lr">Reason (optional)</label><input id="lr" class="lx-input" maxlength="500" formControlName="reason" /></div>
          @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="creating.set(false)">Cancel</button>
            <button class="lx-btn-primary" type="submit" [disabled]="busy()">Send request</button></div>
        </form>
      </lx-modal>
    }
    @if (rejecting(); as r) {
      <lx-modal heading="Reject leave request" (closed)="rejecting.set(null)">
        <form [formGroup]="noteForm" (ngSubmit)="reject(r)" class="space-y-4" novalidate>
          <p class="text-sm">{{ r.userName }}: {{ r.typeName }}, {{ r.days }} day(s). Tell them why.</p>
          <textarea class="lx-input" rows="3" maxlength="500" formControlName="note" aria-label="Reason for rejecting"></textarea>
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="rejecting.set(null)">Cancel</button>
            <button class="lx-btn-primary" type="submit" [disabled]="busy()">Reject</button></div>
        </form>
      </lx-modal>
    }
  `,
})
export class LeavePage {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly auth = inject(AuthService);
  protected readonly me = this.auth.user;
  protected readonly year = new Date().getFullYear();
  protected readonly balances = signal<Balance[]>([]);
  protected readonly types = signal<LeaveType[]>([]);
  protected readonly mine = signal<LeaveRequest[]>([]);
  protected readonly all = signal<LeaveRequest[]>([]);
  protected readonly canApprove = computed(() => (this.me()?.permissions ?? []).includes('LEAVE_APPROVE'));
  protected readonly pending = computed(() => this.all().filter((r) => r.status === 'PENDING'));
  protected readonly creating = signal(false);
  protected readonly rejecting = signal<LeaveRequest | null>(null);
  protected readonly busy = signal(false);
  protected readonly notice = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly form = this.fb.group({
    type: ['ANNUAL', Validators.required], startDate: ['', Validators.required], endDate: ['', Validators.required], reason: [''],
  });
  protected readonly noteForm = this.fb.group({ note: ['', Validators.required] });
  protected readonly pendingPaging = new ClientPaging(() => this.pending());
  protected readonly minePaging = new ClientPaging(() => this.mine());
  protected readonly decisionActions: RowAction[] = [
    { id: 'approve', label: 'Approve', icon: 'check' },
    { id: 'reject', label: 'Reject', icon: 'ban', danger: true },
  ];
  protected readonly ownActions: RowAction[] = [{ id: 'cancel', label: 'Cancel request', icon: 'close', danger: true }];

  protected decide(r: LeaveRequest, action: string): void {
    if (action === 'approve') this.approve(r);
    else this.rejecting.set(r);
  }

  constructor() { this.load(); }

  protected badge(status: string): string {
    return status === 'APPROVED' ? 'lx-badge-ok' : status === 'REJECTED' ? 'lx-badge-bad' : status === 'PENDING' ? 'lx-badge-warn' : 'lx-badge-neutral';
  }

  private load(): void {
    this.api.get<Balance[]>(`/leave/balance?year=${this.year}`).subscribe((r) => this.balances.set(r));
    this.api.get<LeaveType[]>('/leave/types').subscribe((r) => this.types.set(r.filter((t) => t.active)));
    this.api.get<LeaveRequest[]>('/leave/requests/mine').subscribe((r) => this.mine.set(r));
    if (this.canApprove()) this.api.get<LeaveRequest[]>('/leave/requests?status=PENDING').subscribe((r) => this.all.set(r));
  }

  protected submit(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); this.formError.set('Choose the type and both dates.'); return; }
    this.busy.set(true);
    this.formError.set(null);
    this.api.post('/leave/requests', this.form.getRawValue()).subscribe({
      next: () => { this.busy.set(false); this.creating.set(false); this.notice.set('Request sent for approval.'); this.load(); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }

  protected cancel(r: LeaveRequest): void { this.act(`/leave/requests/${r.id}/cancel`, {}, 'Request cancelled.'); }
  protected approve(r: LeaveRequest): void { this.act(`/leave/requests/${r.id}/approve`, {}, `Approved for ${r.userName}.`); }
  protected reject(r: LeaveRequest): void {
    if (this.noteForm.invalid) { this.noteForm.markAllAsTouched(); return; }
    this.act(`/leave/requests/${r.id}/reject`, this.noteForm.getRawValue(), `Rejected for ${r.userName}.`);
    this.rejecting.set(null);
    this.noteForm.reset({ note: '' });
  }

  private act(path: string, body: object, done: string): void {
    this.error.set(null);
    this.api.post(path, body).subscribe({
      next: () => { this.notice.set(done); this.load(); },
      error: (e) => this.error.set(errorMessage(e)),
    });
  }
}

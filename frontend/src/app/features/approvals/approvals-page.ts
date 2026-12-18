import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { ClientPaging } from '../../core/ui/client-paging';
import { TableSearch } from '../../core/ui/table-search';
import { LxSelect } from '../../core/ui/lx-select';
import { Modal } from '../../core/ui/modal';
import { Pager } from '../../core/ui/pager';
import { RowAction, RowMenu } from '../../core/ui/row-menu';

interface ApprovalRequest {
  id: string; action: string; entityId: string; entityLabel: string | null; summary: string; status: string;
  requestedById: string; requestedBy: string; requestedAt: string; decidedBy: string | null; decidedAt: string | null;
  decisionNote: string | null; canDecide: boolean; canCancel: boolean;
}

const ACTION_LABEL: Record<string, string> = { CREDIT_NOTE: 'Credit note', REFUND: 'Refund', PAYMENT_REVERSAL: 'Reverse payment', INVOICE_VOID: 'Void invoice',
  TRUST_WITHDRAWAL: 'Trust withdrawal', TRUST_TRANSFER: 'Pay invoice from trust', TRUST_REVERSAL: 'Trust reversal', DOCUMENT_DISPOSAL: 'Dispose of document', CLIENT_DELETE: 'Delete client', PORTAL_ERASE: 'Erase portal login' };
const BADGE: Record<string, string> = { PENDING: 'lx-badge-warn', APPROVED: 'lx-badge-ok', REJECTED: 'lx-badge-bad', CANCELLED: 'lx-badge-neutral' };

/** Sensitive actions wait here for a second person. Approvers decide; requesters follow or withdraw their own. */
@Component({
  selector: 'lx-approvals',
  imports: [TableSearch, LxSelect, Pager, RowMenu, ReactiveFormsModule, DatePipe, Modal],
  template: `
    <section class="mx-auto max-w-7xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">Approvals</h1>
      <p class="text-navy/70">Credit notes, refunds and voided invoices take effect only after a different person approves them.</p>
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <div class="mt-5 flex flex-wrap items-center gap-2">
        <label class="lx-label mb-0" for="ap-st">Show</label>
        <select id="ap-st" class="lx-input w-44" [value]="status()" (change)="setStatus($any($event.target).value)">
          <option value="PENDING">Waiting</option><option value="">Everything</option><option value="APPROVED">Approved</option>
          <option value="REJECTED">Rejected</option><option value="CANCELLED">Cancelled</option></select>
        <lx-table-search class="mb-0! ml-2 w-72" [paging]="paging" />
      </div>
      <div class="lx-card mt-4 overflow-x-auto p-0">
        <table class="lx-table">
          <thead><tr><th class="p-3">Request</th><th class="p-3">Asked by</th><th class="p-3">Status</th><th class="p-3"><span class="sr-only">Actions</span></th></tr></thead>
          <tbody>
            @for (r of paging.rows(); track r.id) {
              <tr class="border-t border-navy/10">
                <td class="p-3"><span class="font-medium">{{ label(r.action) }}</span> <span class="text-navy/70">{{ r.entityLabel }}</span>
                  <span class="block text-sm text-navy/70">{{ r.summary }}</span></td>
                <td class="p-3">{{ r.requestedBy }}<span class="block text-xs text-navy/70">{{ r.requestedAt | date: 'medium' }}</span></td>
                <td class="p-3"><span [class]="badge(r.status)">{{ r.status }}</span>
                  @if (r.decidedBy) { <span class="block text-xs text-navy/70">by {{ r.decidedBy }}</span> }
                  @if (r.decisionNote) { <span class="block text-xs text-navy/70">{{ r.decisionNote }}</span> }</td>
                <td class="lx-actions">
                  @if (actions(r).length) { <lx-row-menu [actions]="actions(r)" [label]="'Actions for ' + label(r.action) + ' ' + (r.entityLabel ?? '')" (selected)="act(r, $event)" /> }
                  @else if (r.status === 'PENDING') { <span class="text-xs text-navy/70">Another approver decides</span> }
                </td>
              </tr>
            } @empty { <tr><td class="p-6 text-center text-navy/70" colspan="4">Nothing here.</td></tr> }
          </tbody>
        </table>
        <lx-pager [hideWhenFits]="true" [page]="paging.page()" [size]="paging.size()" [total]="paging.total()" (pageChange)="paging.goto($event)" (sizeChange)="paging.setSize($event)" />
      </div>
    </section>

    @if (rejecting(); as r) {
      <lx-modal heading="Reject request" (closed)="rejecting.set(null)">
        <form [formGroup]="noteForm" (ngSubmit)="reject(r)" class="space-y-4" novalidate>
          <p class="text-sm">{{ r.summary }}<br />Tell {{ r.requestedBy }} why.</p>
          <textarea class="lx-input" rows="3" maxlength="500" formControlName="note" aria-label="Reason for rejecting"></textarea>
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="rejecting.set(null)">Cancel</button>
            <button class="lx-btn-primary" type="submit" [disabled]="busy()">Reject</button></div>
        </form>
      </lx-modal>
    }
  `,
})
export class ApprovalsPage {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly items = signal<ApprovalRequest[]>([]);
  protected readonly status = signal('PENDING');
  protected readonly rejecting = signal<ApprovalRequest | null>(null);
  protected readonly busy = signal(false);
  protected readonly notice = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly noteForm = this.fb.group({ note: ['', Validators.required] });
  protected readonly paging = new ClientPaging(() => this.items());
  protected readonly count = computed(() => this.items().length);

  constructor() { this.load(); }

  protected label(a: string): string { return ACTION_LABEL[a] ?? a; }
  protected badge(s: string): string { return BADGE[s] ?? 'lx-badge-neutral'; }
  protected setStatus(s: string): void { this.status.set(s); this.load(); }

  protected actions(r: ApprovalRequest): RowAction[] {
    const a: RowAction[] = [];
    if (r.canDecide) a.push({ id: 'approve', label: 'Approve', icon: 'check' }, { id: 'reject', label: 'Reject', icon: 'ban', danger: true });
    if (r.canCancel) a.push({ id: 'cancel', label: 'Withdraw request', icon: 'close', danger: true });
    return a;
  }

  private load(): void {
    this.api.get<ApprovalRequest[]>(`/approvals${this.status() ? '?status=' + this.status() : ''}`).subscribe({
      next: (r) => { this.items.set(r); this.error.set(null); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected act(r: ApprovalRequest, id: string): void {
    if (id === 'reject') { this.rejecting.set(r); return; }
    this.send(`/approvals/${r.id}/${id}`, {}, id === 'approve' ? 'Approved and carried out.' : 'Request withdrawn.');
  }

  protected reject(r: ApprovalRequest): void {
    if (this.noteForm.invalid) { this.noteForm.markAllAsTouched(); return; }
    this.send(`/approvals/${r.id}/reject`, this.noteForm.getRawValue(), 'Request rejected.');
    this.rejecting.set(null);
    this.noteForm.reset({ note: '' });
  }

  private send(path: string, body: object, done: string): void {
    this.busy.set(true);
    this.error.set(null);
    this.api.post(path, body).subscribe({
      next: () => { this.busy.set(false); this.notice.set(done); this.load(); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { TrustAccount, TrustEntry, TrustSummary, pretty, rwf } from '../../core/legal-models';
import { ClientPaging } from '../../core/ui/client-paging';
import { Modal } from '../../core/ui/modal';
import { Pager } from '../../core/ui/pager';
import { RowAction, RowMenu } from '../../core/ui/row-menu';

const KIND_LABEL: Record<string, string> = { DEPOSIT: 'Deposit', WITHDRAWAL: 'Withdrawal', INVOICE_TRANSFER: 'Paid an invoice', REVERSAL: 'Reversal' };

/**
 * Client trust money: what the firm holds for each client. This is a record, not a bank: nothing here moves money.
 * Deposits are recorded at once; withdrawals, invoice payments and reversals wait for a second person under Approvals.
 */
@Component({
  selector: 'lx-trust',
  imports: [Pager, RowMenu, DatePipe, Modal],
  template: `
    <section class="mx-auto max-w-6xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Trust accounts</h1>
          <p class="text-navy/60">Money the firm holds for clients. This is a record only; amounts are in Rwandan francs.</p></div>
        @for (b of headerButtons(); track b.id) { <button class="lx-btn-primary" type="button" (click)="act(b.id)">{{ b.label }}</button> }
      </div>
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      @if (summary(); as s) {
        <div class="mt-5 grid gap-4 sm:grid-cols-3">
          <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/60">Held for clients</p><p class="mt-2 font-serif text-3xl font-semibold text-navy">{{ rwf(s.totalHeld) }}</p></div>
          <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/60">Clients with funds</p><p class="mt-2 font-serif text-3xl font-semibold text-navy">{{ s.clientsWithFunds }}</p></div>
          <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/60">Last reconciliation</p>
            @if (s.lastReconciliation; as r) {
              <p class="mt-2 font-serif text-2xl font-semibold" [class.text-danger]="r.difference !== 0" [class.text-navy]="r.difference === 0">{{ r.difference === 0 ? 'Balanced' : 'Difference ' + rwf(r.difference) }}</p>
              <p class="text-xs text-navy/60">as at {{ r.periodEnd | date: 'mediumDate' }}</p>
            } @else { <p class="mt-2 font-serif text-2xl font-semibold text-danger">Not done yet</p> }
          </div>
        </div>
      }

      <div class="lx-card mt-5 overflow-x-auto p-0">
        <table class="lx-table">
          <thead><tr><th class="px-4 py-3">Client</th><th class="px-4 py-3 text-right">Balance held</th><th class="px-4 py-3">Last entry</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr></thead>
          <tbody>
            @for (a of paging.rows(); track a.clientId) {
              <tr class="border-t border-navy/10">
                <td class="px-4 py-3 font-medium">{{ a.clientName }}</td>
                <td class="px-4 py-3 text-right tabular-nums">{{ rwf(a.balance) }}</td>
                <td class="px-4 py-3">{{ a.lastEntry ? (a.lastEntry | date: 'mediumDate') : '-' }}</td>
                <td class="lx-actions"><lx-row-menu [actions]="accountActions()" [label]="'Actions for ' + a.clientName" (selected)="accountAction(a, $event)" /></td>
              </tr>
            } @empty { <tr><td colspan="4" class="px-4 py-10 text-center text-navy/60">No client money is recorded yet.</td></tr> }
          </tbody>
        </table>
        <lx-pager [hideWhenFits]="true" [page]="paging.page()" [size]="paging.size()" [total]="paging.total()" (pageChange)="paging.goto($event)" (sizeChange)="paging.setSize($event)" />
      </div>
    </section>

    @if (ledger(); as l) {
      <lx-modal [heading]="'Ledger: ' + l.clientName" (closed)="ledger.set(null)">
        <p class="text-sm text-navy/60">Balance held: <strong class="text-navy">{{ rwf(l.balance) }}</strong>. Entries are never edited; a mistake is corrected by a reversal.</p>
        <div class="mt-3 max-h-96 overflow-auto">
          <table class="lx-table">
            <thead><tr><th class="p-2">Date</th><th class="p-2">What</th><th class="p-2 text-right">Amount</th><th class="p-2"><span class="sr-only">Actions</span></th></tr></thead>
            <tbody>
              @for (e of entries(); track e.id) {
                <tr class="border-t border-navy/10" [class.opacity-60]="e.reversed">
                  <td class="p-2 whitespace-nowrap">{{ e.entryDate | date: 'mediumDate' }}</td>
                  <td class="p-2">{{ kind(e.kind) }}{{ e.reversed ? ' (reversed)' : '' }}<span class="block text-xs text-navy/60">{{ e.description }} - {{ e.recordedBy }}{{ e.reference ? ', ref ' + e.reference : '' }}</span></td>
                  <td class="p-2 text-right tabular-nums" [class.text-danger]="e.signedAmount < 0">{{ e.signedAmount > 0 ? '+' : '-' }} {{ rwf(abs(e.signedAmount)) }}</td>
                  <td class="lx-actions">@if (e.canReverse) { <lx-row-menu [actions]="entryActions" [label]="'Actions for this ' + kind(e.kind).toLowerCase()" (selected)="entryAction(e)" /> }</td>
                </tr>
              } @empty { <tr><td colspan="4" class="p-6 text-center text-navy/60">No entries yet.</td></tr> }
            </tbody>
          </table>
        </div>
      </lx-modal>
    }
  `,
})
export class TrustPage {
  protected readonly api = inject(ApiService);
  protected readonly auth = inject(AuthService);
  protected readonly rwf = rwf;
  protected readonly pretty = pretty;
  protected readonly accounts = signal<TrustAccount[]>([]);
  protected readonly summary = signal<TrustSummary | null>(null);
  protected readonly ledger = signal<TrustAccount | null>(null);
  protected readonly entries = signal<TrustEntry[]>([]);
  protected readonly notice = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly paging = new ClientPaging(() => this.accounts());
  protected readonly canWrite = computed(() => this.auth.hasAny(['TRUST_WRITE']));
  protected readonly canReconcile = computed(() => this.auth.hasAny(['TRUST_RECONCILE']));
  protected readonly entryActions: RowAction[] = [{ id: 'reverse', label: 'Reverse this entry', icon: 'refresh', danger: true }];

  constructor() { this.load(); }

  protected kind(k: string): string { return KIND_LABEL[k] ?? k; }
  protected abs(n: number): number { return Math.abs(n); }

  protected headerButtons(): { id: string; label: string }[] {
    return this.canWrite() ? [{ id: 'deposit', label: 'Record deposit' }] : [];
  }

  protected accountActions(): RowAction[] {
    const a: RowAction[] = [{ id: 'ledger', label: 'View ledger', icon: 'eye' }];
    if (this.canWrite()) a.push({ id: 'deposit', label: 'Record deposit', icon: 'plus' }, { id: 'withdraw', label: 'Request withdrawal', icon: 'arrow' }, { id: 'invoice', label: 'Pay an invoice', icon: 'receipt' });
    return a;
  }

  protected load(): void {
    this.api.get<TrustAccount[]>('/trust/accounts').subscribe({ next: (r) => { this.accounts.set(r); this.error.set(null); }, error: (e) => this.error.set(errorMessage(e)) });
    this.api.get<TrustSummary>('/trust/summary').subscribe({ next: (s) => this.summary.set(s), error: () => undefined });
  }

  protected act(_id: string): void { /* forms arrive with the deposit and withdrawal dialogs */ }

  protected accountAction(a: TrustAccount, id: string): void {
    if (id === 'ledger') this.openLedger(a);
  }

  protected openLedger(a: TrustAccount): void {
    this.ledger.set(a);
    this.entries.set([]);
    this.api.get<TrustEntry[]>(`/trust/accounts/${a.clientId}/entries`).subscribe({ next: (e) => this.entries.set(e), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected entryAction(_e: TrustEntry): void { /* reversal dialog arrives with the other forms */ }
}

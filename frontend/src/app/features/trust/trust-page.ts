import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { downloadFile } from '../../core/ui/list-export';
import { AuthService } from '../../core/auth/auth.service';
import { ClientSummary, PAYMENT_METHODS, TrustAccount, TrustEntry, TrustReconciliation, TrustResult, TrustSummary, pretty, rwf } from '../../core/legal-models';
import { PageResponse } from '../../core/models';
import { ClientPaging } from '../../core/ui/client-paging';
import { TableSearch } from '../../core/ui/table-search';
import { LxSelect } from '../../core/ui/lx-select';
import { Modal } from '../../core/ui/modal';
import { Pager } from '../../core/ui/pager';
import { RowAction, RowMenu } from '../../core/ui/row-menu';

interface OpenInvoice { id: string; invoiceNumber: string; matterReference: string; balance: number }
type Mode = 'deposit' | 'withdraw' | 'invoice' | 'reverse';

const KIND_LABEL: Record<string, string> = { DEPOSIT: 'Deposit', WITHDRAWAL: 'Withdrawal', INVOICE_TRANSFER: 'Paid an invoice', REVERSAL: 'Reversal' };

/**
 * Client trust money: what the firm holds for each client. This is a record, not a bank: nothing here moves money.
 * Deposits are recorded at once; withdrawals, invoice payments and reversals wait for a second person under Approvals.
 */
@Component({
  selector: 'lx-trust',
  imports: [TableSearch, LxSelect, Pager, RowMenu, ReactiveFormsModule, DatePipe, Modal],
  template: `
    <section class="mx-auto max-w-7xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Trust accounts</h1>
          <p class="text-navy/60">Money the firm holds for clients. This is a record only; amounts are in Rwandan francs.</p></div>
        <div class="flex flex-wrap gap-2">
        <button class="lx-btn-ghost" type="button" (click)="pdf('/trust/accounts.pdf', 'trust-balances.pdf')" [disabled]="downloading()">Balances (PDF)</button>
        <button class="lx-btn-ghost" type="button" (click)="pdf('/trust/reconciliations.pdf', 'trust-reconciliations.pdf')" [disabled]="downloading()">Reconciliations (PDF)</button>
        @for (b of headerButtons(); track b.id) { <button class="lx-btn-primary" type="button" (click)="act(b.id)">{{ b.label }}</button> }
        </div>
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

      <div class="mt-6 mb-4 flex gap-1 border-b-2 border-navy/10" role="tablist" aria-label="Trust sections">
        @for (t of tabs; track t.id) {
          <button type="button" role="tab" [attr.aria-selected]="tab() === t.id" [attr.tabindex]="tab() === t.id ? 0 : -1"
                  class="-mb-0.5 border-b-4 px-4 py-2.5 text-sm font-bold transition"
                  [class]="tab() === t.id ? 'border-gold text-navy' : 'border-transparent text-navy/60 hover:border-navy/20 hover:text-navy'" (click)="tab.set(t.id)">{{ t.label }}</button>
        }
      </div>
      @if (tab() === 'accounts') {
      <lx-table-search [paging]="paging" />
      <div class="lx-card overflow-x-auto p-0">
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
      } @else {
        <p class="text-sm text-navy/70">Once a month, enter the balance on the trust bank statement. It is compared with the total of every client ledger as at the same date. A difference is recorded, not hidden: explain it in the notes.</p>
        @if (canReconcile()) {
          <form [formGroup]="reconForm" (ngSubmit)="reconcile()" class="mt-3 grid gap-2 sm:grid-cols-4" novalidate>
            <div><label class="lx-label" for="rc-d">Statement date</label><input id="rc-d" type="date" class="lx-input" [max]="today()" formControlName="periodEnd" /></div>
            <div><label class="lx-label" for="rc-b">Bank balance (RWF)</label><input id="rc-b" type="number" min="0" class="lx-input" formControlName="bankBalance" /></div>
            <div class="sm:col-span-2"><label class="lx-label" for="rc-n">Notes (explain any difference)</label><input id="rc-n" class="lx-input" maxlength="1000" formControlName="notes" /></div>
            <div class="sm:col-span-4 flex justify-end"><button class="lx-btn-primary" type="submit" [disabled]="busy()">Record reconciliation</button></div>
          </form>
        }
        <lx-table-search [paging]="reconPaging" />
        <div class="lx-card mt-4 overflow-x-auto p-0">
          <table class="lx-table">
            <thead><tr><th class="px-4 py-3">As at</th><th class="px-4 py-3 text-right">Bank</th><th class="px-4 py-3 text-right">Ledgers</th><th class="px-4 py-3 text-right">Difference</th><th class="px-4 py-3">By</th></tr></thead>
            <tbody>
              @for (r of reconPaging.rows(); track r.id) {
                <tr class="border-t border-navy/10">
                  <td class="lx-wrap px-4 py-3">{{ r.periodEnd | date: 'mediumDate' }}@if (r.notes) { <span class="block text-xs text-navy/60">{{ r.notes }}</span> }</td>
                  <td class="px-4 py-3 text-right tabular-nums">{{ rwf(r.bankBalance) }}</td>
                  <td class="px-4 py-3 text-right tabular-nums">{{ rwf(r.ledgerTotal) }}</td>
                  <td class="px-4 py-3 text-right tabular-nums"><span [class]="r.difference === 0 ? 'lx-badge-ok' : 'lx-badge-bad'">{{ r.difference === 0 ? 'Balanced' : rwf(r.difference) }}</span></td>
                  <td class="px-4 py-3">{{ r.recordedBy }}</td>
                </tr>
              } @empty { <tr><td colspan="5" class="px-4 py-10 text-center text-navy/60">No reconciliation recorded yet.</td></tr> }
            </tbody>
          </table>
          <lx-pager [hideWhenFits]="true" [page]="reconPaging.page()" [size]="reconPaging.size()" [total]="reconPaging.total()" (pageChange)="reconPaging.goto($event)" (sizeChange)="reconPaging.setSize($event)" />
        </div>
      }
    </section>

    @if (ledger(); as l) {
      <lx-modal [heading]="'Ledger: ' + l.clientName" (closed)="ledger.set(null)">
        <p class="text-sm text-navy/60">Balance held: <strong class="text-navy">{{ rwf(l.balance) }}</strong>. Entries are never edited; a mistake is corrected by a reversal.</p>
        <button class="lx-btn-ghost mt-2" type="button" (click)="pdf('/trust/accounts/' + l.clientId + '/ledger.pdf', 'trust-ledger.pdf')" [disabled]="downloading()">Download ledger (PDF)</button>
        <div class="mt-3 max-h-96 overflow-auto">
          <table class="lx-table">
            <thead><tr><th class="p-2">Date</th><th class="p-2">What</th><th class="p-2 text-right">Amount</th><th class="p-2"><span class="sr-only">Actions</span></th></tr></thead>
            <tbody>
              @for (e of entries(); track e.id) {
                <tr class="border-t border-navy/10" [class.opacity-60]="e.reversed">
                  <td class="p-2 whitespace-nowrap">{{ e.entryDate | date: 'mediumDate' }}</td>
                  <td class="lx-wrap p-2">{{ kind(e.kind) }}{{ e.reversed ? ' (reversed)' : '' }}<span class="block text-xs text-navy/60">{{ e.description }} - {{ e.recordedBy }}{{ e.reference ? ', ref ' + e.reference : '' }}</span></td>
                  <td class="p-2 text-right tabular-nums" [class.text-danger]="e.signedAmount < 0">{{ e.signedAmount > 0 ? '+' : '-' }} {{ rwf(abs(e.signedAmount)) }}</td>
                  <td class="lx-actions">@if (e.canReverse) { <lx-row-menu [actions]="entryActions" [label]="'Actions for this ' + kind(e.kind).toLowerCase()" (selected)="entryAction(e)" /> }</td>
                </tr>
              } @empty { <tr><td colspan="4" class="p-6 text-center text-navy/60">No entries yet.</td></tr> }
            </tbody>
          </table>
        </div>
      </lx-modal>
    }

    @if (mode(); as m) {
      <lx-modal [heading]="title(m)" (closed)="close()">
        @if (m === 'reverse') {
          <form [formGroup]="reverseForm" (ngSubmit)="submitReverse()" class="space-y-3" novalidate>
            <p class="text-sm">Reverse the {{ kind(reversing()?.kind ?? '').toLowerCase() }} of {{ rwf(abs(reversing()?.signedAmount ?? 0)) }}? An opposite entry is added; the original stays on the ledger.</p>
            <div><label class="lx-label" for="tr-rs">Reason</label><input id="tr-rs" class="lx-input" maxlength="500" formControlName="reason" /></div>
            @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
            <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="close()">Cancel</button><button class="lx-btn-primary" type="submit" [disabled]="busy()">Request reversal</button></div>
          </form>
        } @else {
          <form [formGroup]="form" (ngSubmit)="submit(m)" class="space-y-3" novalidate>
            @if (!target()) {
              <div><label class="lx-label" for="tr-c">Client</label>
                <select id="tr-c" class="lx-input" formControlName="clientId"><option value="">Choose a client</option>@for (c of clients(); track c.id) { <option [value]="c.id">{{ c.displayName }}</option> }</select></div>
            } @else { <p class="text-sm">Client: <strong>{{ target()!.clientName }}</strong>@if (m !== 'deposit') { - holds {{ rwf(target()!.balance) }} }</p> }
            @if (m === 'invoice') {
              <div><label class="lx-label" for="tr-i">Invoice</label>
                <select id="tr-i" class="lx-input" formControlName="invoiceId" (change)="pickInvoice()"><option value="">Choose an invoice</option>
                  @for (i of openInvoices(); track i.id) { <option [value]="i.id">{{ i.invoiceNumber }} ({{ i.matterReference }}) owes {{ rwf(i.balance) }}</option> }</select></div>
            }
            <div class="grid gap-2 sm:grid-cols-2">
              <div><label class="lx-label" for="tr-a">Amount (RWF)</label><input id="tr-a" type="number" min="1" class="lx-input" formControlName="amount" /></div>
              @if (m !== 'invoice') {
                <div><label class="lx-label" for="tr-d">Date</label><input id="tr-d" type="date" class="lx-input" [max]="today()" formControlName="entryDate" /></div>
                <div><label class="lx-label" for="tr-m">Method</label><select id="tr-m" class="lx-input" formControlName="method">@for (x of methods; track x) { <option [value]="x">{{ pretty(x) }}</option> }</select></div>
                <div><label class="lx-label" for="tr-r">Reference</label><input id="tr-r" class="lx-input" maxlength="100" formControlName="reference" /></div>
              }
            </div>
            @if (m !== 'invoice') {
              <div><label class="lx-label" for="tr-x">{{ m === 'deposit' ? 'What is it for' : 'Paid to whom, and why' }}</label><input id="tr-x" class="lx-input" maxlength="500" formControlName="description" /></div>
            }
            @if (m !== 'deposit') { <p class="text-xs text-navy/60">This takes effect only after someone else approves it under Approvals.</p> }
            @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
            <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="close()">Cancel</button>
              <button class="lx-btn-primary" type="submit" [disabled]="busy()">{{ m === 'deposit' ? 'Record deposit' : 'Send for approval' }}</button></div>
          </form>
        }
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
  protected readonly downloading = signal(false);

  /** Downloads a printable trust record; the server records each download in the audit trail. */
  protected pdf(path: string, filename: string): void {
    this.downloading.set(true);
    downloadFile(this.api, path, {}, filename, (e) => { this.downloading.set(false); this.error.set(e); });
  }

  protected readonly canReconcile = computed(() => this.auth.hasAny(['TRUST_RECONCILE']));
  protected readonly methods = PAYMENT_METHODS;
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly mode = signal<Mode | null>(null);
  protected readonly target = signal<TrustAccount | null>(null);
  protected readonly reversing = signal<TrustEntry | null>(null);
  protected readonly clients = signal<ClientSummary[]>([]);
  protected readonly openInvoices = signal<OpenInvoice[]>([]);
  protected readonly busy = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly today = () => new Date().toISOString().slice(0, 10);
  protected readonly form = this.fb.group({
    clientId: [''], invoiceId: [''], amount: [0, [Validators.required, Validators.min(1)]], entryDate: [this.today()],
    method: ['BANK_TRANSFER'], reference: [''], description: [''],
  });
  protected readonly reverseForm = this.fb.group({ reason: ['', Validators.required] });
  protected readonly tabs: { id: 'accounts' | 'reconciliation'; label: string }[] = [{ id: 'accounts', label: 'Client accounts' }, { id: 'reconciliation', label: 'Monthly reconciliation' }];
  protected readonly tab = signal<'accounts' | 'reconciliation'>('accounts');
  protected readonly reconciliations = signal<TrustReconciliation[]>([]);
  protected readonly reconPaging = new ClientPaging(() => this.reconciliations());
  protected readonly reconForm = this.fb.group({ periodEnd: [this.today()], bankBalance: [0, [Validators.required, Validators.min(0)]], notes: [''] });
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
    this.api.get<TrustReconciliation[]>('/trust/reconciliations').subscribe({ next: (r) => this.reconciliations.set(r), error: () => undefined });
  }

  protected title(m: Mode): string {
    return { deposit: 'Record a deposit', withdraw: 'Request a withdrawal', invoice: 'Pay an invoice from trust', reverse: 'Reverse an entry' }[m];
  }

  /** Header button: a deposit for any client, so the client has to be chosen. */
  protected act(id: string): void {
    if (id === 'deposit') this.open('deposit', null);
  }

  protected accountAction(a: TrustAccount, id: string): void {
    if (id === 'ledger') this.openLedger(a);
    else this.open(id === 'withdraw' ? 'withdraw' : id === 'invoice' ? 'invoice' : 'deposit', a);
  }

  private open(m: Mode, account: TrustAccount | null): void {
    this.formError.set(null);
    this.attemptKey = null;
    this.target.set(account);
    this.form.reset({ clientId: account?.clientId ?? '', invoiceId: '', amount: 0, entryDate: this.today(), method: 'BANK_TRANSFER', reference: '', description: '' });
    if (!account && !this.clients().length) {
      this.api.get<PageResponse<ClientSummary>>('/clients?size=100').subscribe({ next: (p) => this.clients.set(p.items), error: () => undefined });
    }
    if (m === 'invoice' && account) {
      this.openInvoices.set([]);
      this.api.get<OpenInvoice[]>(`/trust/accounts/${account.clientId}/open-invoices`).subscribe({ next: (l) => this.openInvoices.set(l), error: (e) => this.formError.set(errorMessage(e)) });
    }
    this.mode.set(m);
  }

  protected close(): void { this.mode.set(null); this.reversing.set(null); }

  protected pickInvoice(): void {
    const i = this.openInvoices().find((x) => x.id === this.form.controls.invoiceId.value);
    if (i) this.form.patchValue({ amount: Math.min(i.balance, this.target()?.balance ?? i.balance) });
  }

  /** One key per attempt: sending the same form again after a timeout cannot record the entry twice. */
  private attemptKey: string | null = null;

  protected submit(m: Mode): void {
    const v = this.form.getRawValue();
    const clientId = this.target()?.clientId ?? v.clientId;
    if (!clientId) { this.formError.set('Choose a client.'); return; }
    if (v.amount < 1) { this.formError.set('Enter an amount.'); return; }
    if (m === 'invoice' && !v.invoiceId) { this.formError.set('Choose the invoice to pay.'); return; }
    if (m !== 'invoice' && !v.description.trim()) { this.formError.set('Say what the money is for.'); return; }
    this.attemptKey ??= crypto.randomUUID();
    const amount = Math.round(v.amount);
    const common = { clientId, amount, idempotencyKey: this.attemptKey };
    const body = m === 'invoice' ? { ...common, invoiceId: v.invoiceId }
      : { ...common, method: v.method, reference: v.reference || null, entryDate: v.entryDate, description: v.description.trim() };
    const path = m === 'deposit' ? '/trust/deposits' : m === 'withdraw' ? '/trust/withdrawals' : '/trust/invoice-payments';
    this.send(path, body, m === 'deposit' ? 'Deposit recorded.' : null);
  }

  protected reconcile(): void {
    const v = this.reconForm.getRawValue();
    if (this.reconForm.invalid || !v.periodEnd) { this.error.set('Enter the statement date and the bank balance.'); return; }
    this.busy.set(true);
    this.error.set(null);
    this.api.post<TrustReconciliation>('/trust/reconciliations', { periodEnd: v.periodEnd, bankBalance: Math.round(v.bankBalance), notes: v.notes.trim() || null }).subscribe({
      next: (r) => {
        this.busy.set(false);
        this.notice.set(r.difference === 0 ? 'Reconciliation recorded: the bank balance matches the ledgers.' : 'Reconciliation recorded with a difference of RWF ' + r.difference + '. Explain it in the notes and check again.');
        this.reconForm.reset({ periodEnd: this.today(), bankBalance: 0, notes: '' });
        this.load();
      },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected submitReverse(): void {
    const e = this.reversing();
    if (!e || this.reverseForm.invalid) { this.formError.set('Give the reason for reversing.'); return; }
    this.send(`/trust/entries/${e.id}/reverse`, { reason: this.reverseForm.getRawValue().reason.trim() }, null);
  }

  private send(path: string, body: object, done: string | null): void {
    this.busy.set(true);
    this.formError.set(null);
    this.api.post<TrustResult | object>(path, body).subscribe({
      next: (r) => {
        this.busy.set(false);
        this.attemptKey = null;
        this.mode.set(null);
        this.reversing.set(null);
        const waiting = (r as TrustResult).approval;
        this.notice.set(waiting ? 'Sent for approval. It takes effect once someone else approves it; follow it under Approvals.' : (done ?? 'Recorded.'));
        this.load();
        const open = this.ledger();
        if (open) this.openLedger(open);
      },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }

  protected openLedger(a: TrustAccount): void {
    this.ledger.set(a);
    this.entries.set([]);
    this.api.get<TrustEntry[]>(`/trust/accounts/${a.clientId}/entries`).subscribe({ next: (e) => this.entries.set(e), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected entryAction(e: TrustEntry): void {
    this.formError.set(null);
    this.reverseForm.reset({ reason: '' });
    this.reversing.set(e);
    this.mode.set('reverse');
  }
}

import { HttpErrorResponse } from '@angular/common/http';
import { Component, computed, inject, output, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';
import { ClientSummary, PAYMENT_METHODS, pretty, rwf } from '../../core/legal-models';
import { PageResponse } from '../../core/models';
import { Modal } from '../../core/ui/modal';

interface Open { id: string; invoiceNumber: string; matterReference: string | null; dueDate: string | null; balance: number; overdue: boolean }
interface Applied { invoiceId: string; invoiceNumber: string; amount: number; status: string; balance: number }
interface SplitResult { group: string; total: number; applied: Applied[] }

const TRACEABLE = ['BANK_TRANSFER', 'MOBILE_MONEY', 'CARD', 'CHEQUE'];

/** One payment from a client shared over several of their invoices. */
@Component({
  selector: 'lx-split-payment',
  imports: [Modal],
  template: `
    <lx-modal heading="Record one payment for several invoices" [wide]="true" (closed)="closed.emit()">
      @if (result(); as r) {
        <p class="text-sm" role="status">RWF {{ r.total.toLocaleString('en-US') }} was shared over {{ r.applied.length }} invoice(s).</p>
        <ul class="mt-2 divide-y divide-navy/5 text-sm">
          @for (a of r.applied; track a.invoiceId) { <li class="flex justify-between py-2"><span>{{ a.invoiceNumber }}: {{ rwf(a.amount) }}</span><span class="text-navy/70">{{ pretty(a.status) }}, balance {{ rwf(a.balance) }}</span></li> }
        </ul>
        <div class="mt-4 flex justify-end"><button class="lx-btn-primary" type="button" (click)="closed.emit()">Done</button></div>
      } @else {
        @if (!client()) {
          <label class="lx-label" for="sp-cs">Client</label>
          <input id="sp-cs" class="lx-input" type="search" autocomplete="off" placeholder="Search clients by name, reference or email" (input)="search($any($event.target).value)" />
          <ul class="mt-2 max-h-56 divide-y divide-navy/5 overflow-y-auto text-sm">
            @for (c of clients(); track c.id) { <li><button type="button" class="w-full px-2 py-2 text-left hover:bg-navy/5" (click)="pick(c)">{{ c.displayName }} <span class="text-xs text-navy/70">{{ c.reference }}</span></button></li> }
          </ul>
        } @else {
          <p class="text-sm"><strong>{{ client()!.displayName }}</strong> <button class="ml-2 underline" type="button" (click)="reset()">Change client</button></p>
          @if (loading()) { <p class="mt-3 text-sm text-navy/70">Loading invoices…</p> }
          @else if (!open().length) { <p class="mt-3 text-sm text-navy/70">This client has no invoice waiting for payment.</p> }
          @else {
            <div class="mt-3 flex flex-wrap items-end gap-2">
              <div><label class="lx-label" for="sp-total">Amount received (RWF)</label><input id="sp-total" type="number" min="1" class="lx-input !w-44" [value]="received()" (input)="received.set($any($event.target).value)" /></div>
              <button class="lx-btn-ghost" type="button" (click)="autoShare()">Share it, oldest due first</button>
            </div>
            <div class="mt-3 overflow-x-auto">
              <table class="lx-table">
                <thead><tr><th class="p-2">Invoice</th><th class="p-2">Due</th><th class="p-2 text-right">Balance</th><th class="p-2 text-right">Pay now</th></tr></thead>
                <tbody>
                  @for (o of open(); track o.id) {
                    <tr class="border-t border-navy/10">
                      <td class="p-2">{{ o.invoiceNumber }}<span class="block text-xs text-navy/70">{{ o.matterReference || '' }}</span></td>
                      <td class="p-2" [class.text-danger]="o.overdue">{{ o.dueDate || '-' }}{{ o.overdue ? ' (overdue)' : '' }}</td>
                      <td class="p-2 text-right">{{ rwf(o.balance) }}</td>
                      <td class="p-2 text-right"><label class="sr-only" [for]="'sp-' + o.id">Pay now for {{ o.invoiceNumber }}</label>
                        <input [id]="'sp-' + o.id" type="number" min="0" [max]="o.balance" class="lx-input !w-32 text-right" [value]="amounts()[o.id] ?? ''" (input)="setAmount(o.id, $any($event.target).value)" /></td>
                    </tr>
                  }
                </tbody>
                <tfoot><tr class="border-t border-navy/20 font-semibold"><td class="p-2" colspan="3">Total shared</td><td class="p-2 text-right">{{ rwf(shared()) }}</td></tr></tfoot>
              </table>
            </div>
            @if (received() !== '' && Number(received()) !== shared()) {
              <p class="mt-2 text-sm text-warning" role="status">{{ Number(received()) > shared() ? 'RWF ' + (Number(received()) - shared()).toLocaleString('en-US') + ' of the money received is not shared yet.' : 'More is shared than was received.' }}</p>
            }
            <div class="mt-3 grid gap-3 sm:grid-cols-3">
              <div><label class="lx-label" for="sp-m">Method</label><select id="sp-m" class="lx-input" [value]="method()" (change)="method.set($any($event.target).value)">@for (m of methods; track m) { <option [value]="m">{{ pretty(m) }}</option> }</select></div>
              <div><label class="lx-label" for="sp-r">Reference{{ needsRef() ? ' (required)' : ' (optional)' }}</label><input id="sp-r" class="lx-input" maxlength="100" [value]="reference()" (input)="reference.set($any($event.target).value)" /></div>
              <div><label class="lx-label" for="sp-d">Paid on</label><input id="sp-d" type="date" class="lx-input" [max]="max" [value]="paidOn()" (change)="paidOn.set($any($event.target).value)" /></div>
            </div>
          }
        }
        @if (error()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
        <div class="mt-4 flex justify-end gap-2">
          <button class="lx-btn-ghost" type="button" (click)="closed.emit()">Cancel</button>
          @if (duplicate()) { <button class="lx-btn-ghost" type="button" [disabled]="busy()" (click)="save(true)">It is a different payment - record it</button> }
          @if (open().length) { <button class="lx-btn-primary" type="button" [disabled]="busy()" (click)="save(false)">Record payment</button> }
        </div>
      }
    </lx-modal>
  `,
})
export class SplitPayment {
  private readonly api = inject(ApiService);
  readonly closed = output<void>();
  readonly done = output<SplitResult>();
  protected readonly Number = Number;
  protected readonly pretty = pretty;
  protected readonly rwf = rwf;
  protected readonly methods = PAYMENT_METHODS;
  protected readonly max = new Date().toLocaleDateString('en-CA', { timeZone: 'Africa/Kigali' });
  protected readonly clients = signal<ClientSummary[]>([]);
  protected readonly client = signal<ClientSummary | null>(null);
  protected readonly open = signal<Open[]>([]);
  protected readonly loading = signal(false);
  protected readonly amounts = signal<Record<string, string>>({});
  protected readonly received = signal('');
  protected readonly method = signal('BANK_TRANSFER');
  protected readonly reference = signal('');
  protected readonly paidOn = signal(this.max);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly duplicate = signal(false);
  protected readonly result = signal<SplitResult | null>(null);
  protected readonly needsRef = computed(() => TRACEABLE.includes(this.method()));
  protected readonly shared = computed(() => Object.values(this.amounts()).reduce((s, v) => s + (Number(v) || 0), 0));
  /** One key per attempt, so a retry after a timeout cannot record twice; a changed form starts a new attempt. */
  private key: string | null = null;
  private seq = 0;

  protected search(q: string): void {
    const mine = ++this.seq;
    this.api.get<PageResponse<ClientSummary>>('/clients?size=20' + (q.trim() ? '&q=' + encodeURIComponent(q.trim()) : '')).subscribe({
      next: (p) => { if (mine === this.seq) this.clients.set(p.items); }, error: () => this.clients.set([]),
    });
  }

  protected pick(c: ClientSummary): void {
    this.client.set(c);
    this.loading.set(true);
    this.error.set(null);
    this.api.get<Open[]>(`/billing/clients/${c.id}/open-invoices`).subscribe({
      next: (o) => { this.open.set(o); this.loading.set(false); },
      error: (e) => { this.loading.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected reset(): void { this.client.set(null); this.open.set([]); this.amounts.set({}); this.received.set(''); this.error.set(null); this.duplicate.set(false); this.key = null; }

  protected setAmount(id: string, v: string): void { this.amounts.update((a) => ({ ...a, [id]: v })); this.key = null; this.duplicate.set(false); }

  /** Pays the oldest due invoices in full first; the last one gets whatever is left. */
  protected autoShare(): void {
    let left = Math.floor(Number(this.received()));
    if (!Number.isFinite(left) || left <= 0) { this.error.set('Enter the amount received first.'); return; }
    this.error.set(null);
    const next: Record<string, string> = {};
    for (const o of this.open()) {
      const pay = Math.min(left, o.balance);
      if (pay > 0) next[o.id] = String(pay);
      left -= pay;
    }
    this.amounts.set(next);
    this.key = null;
    if (left > 0) this.error.set(`RWF ${left.toLocaleString('en-US')} is more than these invoices need. Keep the extra in the client trust account, or record it on one invoice.`);
  }

  protected save(confirmDuplicate: boolean): void {
    const allocations = this.open().map((o) => ({ invoiceId: o.id, amount: Math.floor(Number(this.amounts()[o.id]) || 0), balance: o.balance })).filter((a) => a.amount > 0);
    if (!allocations.length) { this.error.set('Enter how much goes to at least one invoice.'); return; }
    const over = this.open().find((o) => (Number(this.amounts()[o.id]) || 0) > o.balance);
    if (over) { this.error.set(`${over.invoiceNumber} only needs ${rwf(over.balance)}.`); return; }
    if (this.needsRef() && !this.reference().trim()) { this.error.set('Enter the reference from the receipt or statement so this payment can be matched.'); return; }
    this.key ??= crypto.randomUUID();
    this.busy.set(true);
    this.error.set(null);
    this.api.post<SplitResult>('/billing/payments/split', {
      allocations: allocations.map((a) => ({ invoiceId: a.invoiceId, amount: a.amount })), method: this.method(), reference: this.reference().trim() || null,
      paidOn: this.paidOn(), idempotencyKey: this.key, confirmDuplicate,
    }).subscribe({
      next: (r) => { this.busy.set(false); this.key = null; this.result.set(r); this.done.emit(r); },
      error: (e) => {
        this.busy.set(false);
        const code = e instanceof HttpErrorResponse ? (e.error as { error?: { code?: string } } | null)?.error?.code : undefined;
        this.duplicate.set(code === 'DUPLICATE_REFERENCE');
        this.error.set(errorMessage(e));
      },
    });
  }
}

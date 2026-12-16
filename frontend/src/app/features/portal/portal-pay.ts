import { DatePipe } from '@angular/common';
import { Component, inject, input, output, signal } from '@angular/core';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';

export interface PaymentClaim {
  id: string; invoiceId: string; invoiceNumber: string; amount: number; method: string; reference: string | null; paidOn: string;
  status: 'WAITING' | 'ACCEPTED' | 'REJECTED'; rejectReason: string | null; createdAt: string; receiptName: string;
}

export const CLAIM_METHODS: [string, string][] = [['BANK_TRANSFER', 'Bank transfer'], ['MOBILE_MONEY', 'Mobile Money'], ['CASH_DEPOSIT', 'Cash deposit at the bank']];

/** "I have paid" on one invoice: amount, date, method, reference and a photo or PDF of the receipt. It is a claim; the firm confirms it. */
@Component({
  selector: 'lx-portal-pay',
  imports: [DatePipe],
  template: `
    @if (claim(); as c) {
      <p class="mt-2 rounded-lg p-2 text-sm" [class]="c.status === 'REJECTED' ? 'bg-danger/10 text-danger' : c.status === 'ACCEPTED' ? 'bg-success/10 text-success' : 'bg-gold/15 text-navy'" role="status">
        @switch (c.status) {
          @case ('WAITING') { You told us on {{ c.createdAt | date: 'mediumDate' }} that you paid RWF {{ c.amount }}. The firm will confirm it soon. }
          @case ('ACCEPTED') { The firm confirmed your payment of RWF {{ c.amount }}. }
          @case ('REJECTED') { The firm could not confirm your payment of RWF {{ c.amount }}: {{ c.rejectReason }} }
        }
        <button type="button" class="ml-1 underline" (click)="receipt(c)">Your receipt</button>
      </p>
    }
    @if (payable() && claim()?.status !== 'WAITING') {
      @if (!open()) {
        <button type="button" class="lx-btn-ghost mt-2" (click)="open.set(true)">I have paid</button>
      } @else {
        <form class="mt-3 grid gap-3 rounded-lg border border-navy/10 p-3 sm:grid-cols-2" (submit)="$event.preventDefault(); send(amount.value, paidOn.value, method.value, reference.value)">
          <p class="text-xs text-navy/70 sm:col-span-2">Tell us about your payment and attach the receipt. Your balance changes once the firm confirms it.</p>
          @if (error()) { <p class="rounded-lg bg-danger/10 p-2 text-sm text-danger sm:col-span-2" role="alert">{{ error() }}</p> }
          <div><label class="lx-label" [for]="'pc-a-' + invoiceId()">Amount paid (RWF)</label>
            <input [id]="'pc-a-' + invoiceId()" #amount class="lx-input" type="number" min="1" [max]="balance()" [value]="balance()" inputmode="numeric" /></div>
          <div><label class="lx-label" [for]="'pc-d-' + invoiceId()">Date paid</label>
            <input [id]="'pc-d-' + invoiceId()" #paidOn class="lx-input" type="date" [max]="today" [value]="today" /></div>
          <div><label class="lx-label" [for]="'pc-m-' + invoiceId()">How did you pay?</label>
            <select [id]="'pc-m-' + invoiceId()" #method class="lx-input">@for (m of methods; track m[0]) { <option [value]="m[0]">{{ m[1] }}</option> }</select></div>
          <div><label class="lx-label" [for]="'pc-r-' + invoiceId()">Bank or Mobile Money reference</label>
            <input [id]="'pc-r-' + invoiceId()" #reference class="lx-input" maxlength="100" /></div>
          <div class="sm:col-span-2"><label class="lx-label" [for]="'pc-f-' + invoiceId()">Receipt (photo or PDF)</label>
            <input [id]="'pc-f-' + invoiceId()" type="file" class="lx-input" accept="image/*,application/pdf" (change)="pick($event)" /></div>
          <div class="flex gap-2 sm:col-span-2">
            <button type="button" class="lx-btn-ghost" (click)="open.set(false)">Cancel</button>
            <button type="submit" class="lx-btn-primary" [disabled]="busy()">Send</button>
          </div>
        </form>
      }
    }
  `,
})
export class PortalPay {
  private readonly api = inject(ApiService);
  readonly invoiceId = input.required<string>();
  readonly invoiceNumber = input.required<string>();
  readonly balance = input.required<number>();
  readonly payable = input.required<boolean>();
  readonly claim = input<PaymentClaim | null>(null);
  readonly changed = output<void>();
  protected readonly methods = CLAIM_METHODS;
  protected readonly open = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly today = new Date().toISOString().slice(0, 10);
  private file: File | null = null;

  protected pick(e: Event): void { this.file = (e.target as HTMLInputElement).files?.[0] ?? null; }

  protected send(amount: string, paidOn: string, method: string, reference: string): void {
    const n = Number(amount);
    if (!Number.isFinite(n) || n <= 0) { this.error.set('Enter the amount you paid.'); return; }
    if (n > this.balance()) { this.error.set('The amount is more than the balance.'); return; }
    if (!paidOn) { this.error.set('Enter the date you paid.'); return; }
    if (!this.file) { this.error.set('Attach a photo or PDF of your receipt.'); return; }
    const form = new FormData();
    form.append('amount', String(Math.round(n)));
    form.append('paidOn', paidOn);
    form.append('method', method);
    if (reference.trim()) form.append('reference', reference.trim());
    form.append('receipt', this.file);
    this.error.set(null);
    this.busy.set(true);
    this.api.upload(`/portal/invoices/${this.invoiceId()}/payment-claims`, form).subscribe({
      next: () => { this.busy.set(false); this.open.set(false); this.file = null; this.changed.emit(); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected receipt(c: PaymentClaim): void {
    this.api.blob(`/portal/payment-claims/${c.id}/receipt`).subscribe({ next: (r) => saveBlob(r.body as Blob, c.receiptName), error: (e) => this.error.set(errorMessage(e)) });
  }
}

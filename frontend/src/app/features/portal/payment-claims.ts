import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { I18n, TPipe } from '../../core/i18n/i18n';
import { CLAIM_METHODS } from './portal-pay';

export interface StaffClaim {
  id: string; invoiceId: string; invoiceNumber: string; clientId: string; clientName: string; amount: number; invoiceBalance: number;
  method: string; reference: string | null; paidOn: string; status: 'WAITING' | 'ACCEPTED' | 'REJECTED'; rejectReason: string | null;
  createdAt: string; receiptName: string; duplicateReference: boolean; correctsReason?: string | null;
}

/** Finance queue of "I have paid" claims: look at the receipt, then accept (which records the payment) or reject with a reason. */
@Component({
  selector: 'lx-payment-claims',
  imports: [DatePipe, TPipe],
  template: `
    <p class="mb-3 text-sm text-navy/70">{{ 'A client says they paid and attached a receipt. The invoice does not change until you accept: accepting records the payment, so check the receipt against the bank or Mobile Money statement first.' | t }}</p>
    @if (error()) { <p class="mb-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
    <ul class="space-y-3">
      @for (c of claims(); track c.id) {
        <li class="lx-card">
          <div class="flex flex-wrap items-start justify-between gap-3">
            <div>
              <p class="font-medium text-navy">{{ c.clientName }} - {{ 'invoice' | t }} {{ c.invoiceNumber }}</p>
              <p class="text-sm">{{ 'RWF {amount} by {method} on {date}' | t: { amount: c.amount, method: (methodName(c.method) | t), date: (c.paidOn | date: 'mediumDate') ?? '' } }}@if (c.reference) { , {{ 'reference' | t }} {{ c.reference }} }</p>
              <p class="text-xs text-navy/70">{{ 'Sent {date} - balance on the invoice now RWF {balance}' | t: { date: (c.createdAt | date: 'medium') ?? '', balance: c.invoiceBalance } }}</p>
              @if (c.correctsReason) { <p class="mt-1 text-sm text-navy/80">{{ 'The client corrected this report. The firm first said:' | t }} {{ c.correctsReason }}</p> }
              @if (c.duplicateReference) { <p class="mt-1 text-sm font-medium text-danger" role="alert">{{ 'This reference was already used on another payment or claim. Check before accepting.' | t }}</p> }
              @if (c.amount > c.invoiceBalance) { <p class="mt-1 text-sm font-medium text-danger" role="alert">{{ 'The amount is more than the balance now. Lower it when you accept.' | t }}</p> }
            </div>
            <div class="flex flex-wrap items-center gap-2">
              <button type="button" class="lx-btn-ghost" (click)="receipt(c)">{{ 'View receipt' | t }}</button>
              @if (c.status === 'WAITING') {
                <button type="button" class="lx-btn-ghost" (click)="begin('reject', c)">{{ 'Reject' | t }}</button>
                <button type="button" class="lx-btn-primary" (click)="begin('accept', c)">{{ 'Accept' | t }}</button>
              } @else if (c.status === 'ACCEPTED') { <span class="lx-badge-ok">{{ 'Accepted' | t }}</span> }
              @else { <span class="lx-badge-neutral">{{ 'Rejected' | t }}</span> }
            </div>
          </div>
          @if (active()?.id === c.id) {
            @if (mode() === 'accept') {
              <form class="mt-3 grid gap-3 border-t border-navy/10 pt-3 sm:grid-cols-2" (submit)="$event.preventDefault(); accept(c, amount.value, paidOn.value, method.value, reference.value)">
                <p class="text-xs text-navy/70 sm:col-span-2">{{ 'This is what will be recorded as the payment. Change it if the bank received a different amount.' | t }}</p>
                <div><label class="lx-label" [for]="'pq-a-' + c.id">{{ 'Amount received (RWF)' | t }}</label><input [id]="'pq-a-' + c.id" #amount class="lx-input" type="number" min="1" [value]="c.amount" /></div>
                <div><label class="lx-label" [for]="'pq-d-' + c.id">{{ 'Date paid' | t }}</label><input [id]="'pq-d-' + c.id" #paidOn class="lx-input" type="date" [value]="c.paidOn" /></div>
                <div><label class="lx-label" [for]="'pq-m-' + c.id">{{ 'Method' | t }}</label>
                  <select [id]="'pq-m-' + c.id" #method class="lx-input">@for (m of methods; track m[0]) { <option [value]="m[0]" [selected]="m[0] === c.method">{{ m[1] | t }}</option> }</select></div>
                <div><label class="lx-label" [for]="'pq-r-' + c.id">{{ 'Reference' | t }}</label><input [id]="'pq-r-' + c.id" #reference class="lx-input" maxlength="100" [value]="c.reference ?? ''" /></div>
                <div class="flex gap-2 sm:col-span-2"><button type="button" class="lx-btn-ghost" (click)="active.set(null)">{{ 'Cancel' | t }}</button><button type="submit" class="lx-btn-primary" [disabled]="busy()">{{ 'Record payment' | t }}</button></div>
              </form>
            } @else {
              <div class="mt-3 flex flex-wrap gap-2 border-t border-navy/10 pt-3">
                <label class="sr-only" [for]="'pq-x-' + c.id">{{ 'Reason the client will see' | t }}</label>
                <input [id]="'pq-x-' + c.id" #why class="lx-input flex-1" maxlength="500" [placeholder]="'Reason the client will see' | t" />
                <button type="button" class="lx-btn-ghost" (click)="active.set(null)">{{ 'Cancel' | t }}</button>
                <button type="button" class="lx-btn-primary" [disabled]="busy()" (click)="reject(c, why.value)">{{ 'Reject' | t }}</button>
              </div>
            }
          }
        </li>
      } @empty { <li class="lx-card text-center text-navy/70">{{ 'No payments are waiting.' | t }}</li> }
    </ul>
  `,
})
export class PaymentClaims {
  private readonly api = inject(ApiService);
  private readonly i18n = inject(I18n);
  readonly claims = signal<StaffClaim[]>([]);
  protected readonly methods = CLAIM_METHODS;
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly active = signal<StaffClaim | null>(null);
  protected readonly mode = signal<'accept' | 'reject'>('accept');

  constructor() { this.load(); }

  protected load(): void {
    this.api.get<StaffClaim[]>('/portal-requests/payment-claims').subscribe({ next: (r) => this.claims.set(r), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected methodName(m: string): string { return this.methods.find((x) => x[0] === m)?.[1] ?? m; }

  protected begin(mode: 'accept' | 'reject', c: StaffClaim): void { this.mode.set(mode); this.active.set(c); this.error.set(null); }

  protected receipt(c: StaffClaim): void {
    this.api.blob(`/portal-requests/payment-claims/${c.id}/receipt`).subscribe({ next: (r) => saveBlob(r.body as Blob, c.receiptName), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected accept(c: StaffClaim, amount: string, paidOn: string, method: string, reference: string): void {
    const n = Number(amount);
    if (!Number.isFinite(n) || n <= 0) { this.error.set(this.i18n.t('Enter the amount received.')); return; }
    this.run(`/portal-requests/payment-claims/${c.id}/accept`, { amount: Math.round(n), paidOn, method, reference: reference.trim() });
  }

  protected reject(c: StaffClaim, why: string): void {
    if (!why.trim()) { this.error.set(this.i18n.t('Give the client a reason.')); return; }
    this.run(`/portal-requests/payment-claims/${c.id}/reject`, { reason: why.trim() });
  }

  private run(path: string, body: unknown): void {
    this.busy.set(true);
    this.error.set(null);
    this.api.post<void>(path, body).subscribe({
      next: () => { this.busy.set(false); this.active.set(null); this.load(); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

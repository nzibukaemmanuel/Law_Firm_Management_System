import { HttpErrorResponse } from '@angular/common/http';
import { DatePipe, DecimalPipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, RouterLink } from '@angular/router';
import { downloadFile } from '../../core/ui/list-export';
import { SplitPayment } from './split-payment';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import {
  ActionOutcome, BillingSummary, ClientSummary, ExpenseItem, InvoiceDetail, InvoiceItem, InvoiceSummary, MatterSummary, PAYMENT_METHODS, TimeEntryItem, pretty, rwf,
} from '../../core/legal-models';
import { PageResponse } from '../../core/models';
import { PageResult, ServerPaging } from '../../core/ui/server-paging';
import { TableSearch } from '../../core/ui/table-search';
import { Modal } from '../../core/ui/modal';
import { Pager } from '../../core/ui/pager';
import { RowAction, RowMenu } from '../../core/ui/row-menu';
import { LxSelect } from '../../core/ui/lx-select';

const STATUS_BADGE: Record<string, string> = {
  DRAFT: 'lx-badge-neutral', ISSUED: 'lx-badge-warn', PARTIALLY_PAID: 'lx-badge-warn', PAID: 'lx-badge-ok', CREDITED: 'lx-badge-neutral', VOID: 'lx-badge-bad',
};

const OTHER_REASON = 'Other (describe below)';
/** Why an invoice that has not been paid may need cancelling. The chosen text, with any details, is saved as the reason. */
const VOID_REASONS = [
  { group: 'Wrong details', reasons: ['Issued to the wrong client or billing entity', 'Billed against the wrong matter', 'Wrong amount, rate or hours', 'Wrong tax rate or tax treatment', 'Wrong billing details (name, address or TIN)'] },
  { group: 'Duplicates and mistakes', reasons: ['Duplicate invoice', 'Issued by mistake or too early', 'Includes time or expenses that should not be billed', 'Work already billed on another invoice'] },
  { group: 'Agreement changed', reasons: ['Client disputed the invoice', 'Fee agreement changed or fee waived', 'Replaced by a corrected invoice'] },
  { group: 'Other', reasons: [OTHER_REASON] },
];
@Component({
  selector: 'lx-billing',
  imports: [TableSearch, LxSelect, Pager, RowMenu, ReactiveFormsModule, DatePipe, DecimalPipe, Modal, RouterLink, SplitPayment],
  template: `
    <section class="mx-auto max-w-7xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Billing</h1>
          <p class="text-navy/70">Invoices, payments, time and expenses. Amounts are in Rwandan francs.</p></div>
        <div class="flex flex-wrap gap-2">
          <button class="lx-btn-ghost" type="button" (click)="exportInvoices('csv')" [disabled]="exporting()">Download invoices (spreadsheet)</button>
          <button class="lx-btn-ghost" type="button" (click)="exportInvoices('pdf')" [disabled]="exporting()">Download invoices (PDF)</button>
          @if (canPay()) { <button class="lx-btn-ghost" type="button" (click)="splitOpen.set(true)">Record one payment for several invoices</button> }
          @if (canLogTime()) { <button class="lx-btn-ghost" type="button" (click)="openTime()">Log time</button> }
          @if (canExpense()) { <button class="lx-btn-ghost" type="button" (click)="openExpense()">Add expense</button> }
          @if (canInvoice()) { <button class="lx-btn-primary" type="button" (click)="openInvoice()">New invoice</button> }
        </div>
      </div>

      @if (summary(); as s) {
        <div class="mt-5 grid gap-4 sm:grid-cols-3">
          <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/70">Outstanding</p><p class="mt-2 font-serif text-3xl font-semibold text-navy">{{ rwf(s.outstanding) }}</p><p class="text-xs text-navy/70">{{ s.issuedCount }} open invoices</p></div>
          <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/70">Overdue</p><p class="mt-2 font-serif text-3xl font-semibold" [class.text-danger]="s.overdue > 0">{{ rwf(s.overdue) }}</p></div>
          <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/70">Collected this month</p><p class="mt-2 font-serif text-3xl font-semibold text-navy">{{ rwf(s.collectedThisMonth) }}</p><p class="text-xs text-navy/70">Cash received, less refunds</p></div>
          @if (s.withheldThisMonth > 0 || s.creditedThisMonth > 0) {
            <div class="lx-card sm:col-span-3" data-testid="non-cash"><p class="text-xs text-navy/70">Settled without cash this month: <strong>{{ rwf(s.withheldThisMonth) }}</strong> tax withheld by clients, <strong>{{ rwf(s.creditedThisMonth) }}</strong> credit notes.</p></div>
          }
        </div>
      }
      @if (flash()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ flash() }}</p> }
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <div class="mt-5 flex flex-wrap items-center gap-2">
        <label class="lx-label mb-0" for="bl-st">Status</label>
        <select id="bl-st" class="lx-input w-44" [value]="status()" (change)="setStatus($any($event.target).value)">
          <option value="">All</option>@for (s of statuses; track s) { <option [value]="s">{{ pretty(s) }}</option> }</select>
        <lx-table-search class="mb-0! ml-2 w-72" [paging]="paging" />
      </div>
      <div class="lx-card mt-4 overflow-x-auto p-0">
        <table class="lx-table">
          <thead class="border-b border-navy/10 bg-soft text-xs uppercase tracking-wide text-navy/70">
            <tr><th class="px-4 py-3">Invoice</th><th class="px-4 py-3">Client / matter</th><th class="px-4 py-3 text-right">Total</th><th class="px-4 py-3 text-right">Paid</th><th class="px-4 py-3 text-right">Balance</th><th class="px-4 py-3">Due</th><th class="px-4 py-3">Status</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr>
          </thead>
          <tbody>
            @for (i of paging.rows(); track i.id) {
              <tr class="cursor-pointer border-b border-navy/5 last:border-0 hover:bg-soft/60" tabindex="0" (click)="view(i.id)" (keydown.enter)="view(i.id)">
                <td class="px-4 py-3 font-medium">{{ i.invoiceNumber || 'Draft' }}</td>
                <td class="px-4 py-3">{{ i.clientName }}<span class="block text-xs text-navy/70">{{ i.matterReference || 'No matter' }}</span></td>
                <td class="px-4 py-3 text-right tabular-nums">{{ rwf(i.total) }}</td>
                <td class="px-4 py-3 text-right tabular-nums">{{ rwf(i.paidAmount) }}</td>
                <td class="px-4 py-3 text-right tabular-nums">{{ rwf(i.balance) }}</td>
                <td class="px-4 py-3">@if (i.dueDate) { <span [class]="i.overdue ? 'font-medium text-danger' : ''">{{ i.dueDate | date: 'mediumDate' }}{{ i.overdue ? ' (overdue)' : '' }}</span> } @else { - }</td>
                <td class="px-4 py-3"><span [class]="badge(i.status)">{{ pretty(i.status) }}</span></td>
                <td class="lx-actions"><lx-row-menu [actions]="rowActions(i)" [label]="'Actions for invoice ' + (i.invoiceNumber || 'draft')" (selected)="rowAction(i, $event)" /></td>
              </tr>
            } @empty { <tr><td colspan="7" class="px-4 py-10 text-center text-navy/70">No invoices.</td></tr> }
          </tbody>
        </table>
        <lx-pager [page]="paging.page()" [size]="paging.size()" [total]="paging.total()" (pageChange)="goPage($event)" (sizeChange)="setSize($event)" />
      </div>
    </section>

    @if (detail(); as d) {
      <lx-modal [heading]="d.summary.invoiceNumber || 'Draft invoice'" (closed)="detail.set(null)">
        <p class="flex flex-wrap items-center gap-2 text-sm"><span [class]="badge(d.summary.status)">{{ pretty(d.summary.status) }}</span>
          <span class="text-navy/70">{{ d.summary.clientName }}{{ d.summary.matterReference ? ' - ' + d.summary.matterReference : '' }}</span></p>
        <table class="mt-3 w-full text-sm">
          <thead class="text-xs uppercase text-navy/70"><tr><th class="py-1 text-left">Description</th><th class="w-16 py-1 pl-4 text-right">Qty</th><th class="w-28 py-1 pl-6 text-right">Unit price</th><th class="w-28 py-1 pl-6 text-right">Amount</th></tr></thead>
          <tbody>@for (it of d.items; track it.lineNo) {
            <tr class="border-t border-navy/5"><td class="py-1.5 pr-2">{{ it.description }}</td><td class="pl-4 text-right tabular-nums">{{ it.quantity }}</td><td class="pl-6 text-right tabular-nums">{{ it.unitAmount | number }}</td><td class="pl-6 text-right tabular-nums">{{ it.amount | number }}</td></tr>
          }</tbody>
        </table>
        <dl class="mt-3 ml-auto grid w-64 grid-cols-2 gap-y-1 text-sm">
          <dt class="text-navy/70">Subtotal</dt><dd class="text-right tabular-nums">{{ rwf(d.subtotal) }}</dd>
          <dt class="text-navy/70">Tax ({{ d.taxRate }}%)</dt><dd class="text-right tabular-nums">{{ rwf(d.taxAmount) }}</dd>
          <dt class="font-semibold">Total</dt><dd class="text-right font-semibold tabular-nums">{{ rwf(d.summary.total) }}</dd>
          @if (d.creditedAmount) { <dt class="text-navy/70">Credit notes</dt><dd class="text-right tabular-nums">- {{ rwf(d.creditedAmount) }}</dd> }
          <dt class="text-navy/70">Paid</dt><dd class="text-right tabular-nums">{{ rwf(d.summary.paidAmount) }}</dd>
          @if (d.withheldAmount) { <dt class="text-navy/70">Tax withheld</dt><dd class="text-right tabular-nums">{{ rwf(d.withheldAmount) }}</dd> }
          @if (d.refundedAmount) { <dt class="text-navy/70">Refunded</dt><dd class="text-right tabular-nums">- {{ rwf(d.refundedAmount) }}</dd> }
          <dt class="font-semibold">Balance</dt><dd class="text-right font-semibold tabular-nums">{{ rwf(d.summary.balance) }}</dd>
        </dl>
        @if (d.voidReason) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm">Voided: {{ d.voidReason }}</p> }
        <h3 class="mt-4 text-xs font-semibold uppercase tracking-wide text-navy/70">Payments</h3>
        <ul class="mt-1 divide-y divide-navy/5 text-sm">
          @for (p of d.payments; track p.id) { <li class="flex justify-between py-1.5" [class.opacity-60]="p.reversed"><span [class.line-through]="p.reversed">{{ p.paidOn | date: 'mediumDate' }} - {{ pretty(p.method) }} {{ p.reference }} <span class="text-navy/70">by {{ p.recordedBy }}</span></span>
            @for (f of p.proofs ?? []; track f.id) { <button type="button" class="text-xs underline" [attr.aria-label]="'Open proof ' + f.filename" (click)="openProof(d, p, f)">Proof: {{ f.filename }}</button> }
            @if (!p.reversed && canReverse() && (p.proofs?.length ?? 0) < 3) {
              <label class="cursor-pointer text-xs underline">Add proof<input type="file" class="sr-only" accept="application/pdf,image/png,image/jpeg" [attr.aria-label]="'Add proof for payment of ' + rwf(p.amount)" (change)="addProof(d, p, $event)" /></label>
            }
            @if ((p.splitCount ?? 0) > 1) { <span class="text-xs text-navy/70" data-testid="split-part">Part of one payment shared over {{ p.splitCount }} invoices</span> }
            @if ((p.excessToTrust ?? 0) > 0) { <span class="text-xs text-navy/70" data-testid="in-trust">{{ rwf(p.excessToTrust) }} kept in trust</span> }
            @if (p.reversed) { <span class="text-xs text-danger">Reversed: {{ p.reversalReason }}</span> }
            @else { <button type="button" class="text-xs underline" [attr.aria-label]="'Receipt for payment of ' + rwf(p.amount)" (click)="receipt(d, p)">Receipt</button> }
            @if (!p.reversed && canReverse() && p.method !== 'TRUST' && d.summary.status !== 'VOID') { <button type="button" class="text-xs underline" [attr.aria-label]="'Reverse payment of ' + rwf(p.amount)" (click)="startReverse(p.id)">Reverse</button> }
            <span class="tabular-nums">{{ rwf(p.amount) }}@if (p.withheldAmount) { <span class="block text-xs text-navy/70">+ {{ rwf(p.withheldAmount) }} withheld ({{ p.whtCertificate }})</span> }</span></li>
          } @empty { <li class="py-1.5 text-navy/70">No payments yet.</li> }
        </ul>
        @if (reversing(); as pid) {
          <form id="rv-form" class="mt-2 grid gap-2 rounded-lg bg-warning/10 p-3 sm:grid-cols-4" (submit)="$event.preventDefault(); reversePayment(d, pid)" novalidate>
            <div class="sm:col-span-4"><label class="lx-label" for="rv-r">Why is this payment being reversed?</label><input id="rv-r" class="lx-input" maxlength="500" [value]="reverseReason()" (input)="reverseReason.set($any($event.target).value)" /></div>
            <p class="text-xs text-navy/70 sm:col-span-4">The payment stays on record, marked as reversed. The balance goes back up and the client is told. Use this for a payment that was typed wrongly or never arrived.</p>
            <div class="flex justify-end gap-2 sm:col-span-4"><button class="lx-btn-ghost" type="button" (click)="reversing.set(null)">Cancel</button><button class="lx-btn-primary" type="submit" [disabled]="busy()">Reverse payment</button></div>
          </form>
        }
        @if (d.creditNotes?.length) {
          <h3 class="mt-4 text-xs font-semibold uppercase tracking-wide text-navy/70">Credit notes</h3>
          <ul class="mt-1 divide-y divide-navy/5 text-sm">
            @for (c of d.creditNotes; track c.id) { <li class="flex justify-between py-1.5"><span>{{ c.creditNumber }} - {{ c.reason }} <span class="text-navy/70">by {{ c.createdBy }}</span></span><span class="tabular-nums">- {{ rwf(c.amount) }}</span></li> }
          </ul>
        }
        @if (d.refunds?.length) {
          <h3 class="mt-4 text-xs font-semibold uppercase tracking-wide text-navy/70">Refunds</h3>
          <ul class="mt-1 divide-y divide-navy/5 text-sm">
            @for (f of d.refunds; track f.id) { <li class="flex justify-between py-1.5"><span>{{ f.refundedOn | date: 'mediumDate' }} - {{ pretty(f.method) }} {{ f.reference }} - {{ f.reason }} <span class="text-navy/70">by {{ f.recordedBy }}</span></span><span class="tabular-nums">- {{ rwf(f.amount) }}</span></li> }
          </ul>
        }
        @if (notice()) { <p class="mt-3 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }
        @if (formError()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
        @if (d.canCredit || d.canRefund) {
          <div class="mt-4 flex flex-wrap justify-end gap-2 border-t border-navy/10 pt-4">
            @if (d.canCredit) { <button class="lx-btn-ghost" type="button" (click)="adjust.set(adjust() === 'credit' ? null : 'credit')">Issue credit note</button> }
            @if (d.canRefund) { <button class="lx-btn-ghost" type="button" (click)="adjust.set(adjust() === 'refund' ? null : 'refund'); refundForm.patchValue({ amount: d.refundableAmount ?? 0 })">Record refund</button> }
          </div>
          @if (adjust() === 'credit') {
            <form [formGroup]="creditForm" (ngSubmit)="credit(d)" class="mt-3 grid gap-2 sm:grid-cols-3" novalidate>
              <div><label class="lx-label" for="cn-a">Credit amount (RWF)</label><input id="cn-a" type="number" min="1" class="lx-input" formControlName="amount" /></div>
              <div class="sm:col-span-2"><label class="lx-label" for="cn-r">Reason</label><input id="cn-r" class="lx-input" maxlength="500" formControlName="reason" /></div>
              <p class="text-xs text-navy/70 sm:col-span-3">A credit note lowers what the client owes. If they have already paid, the excess can then be refunded.</p>
              <div class="sm:col-span-3 flex justify-end"><button class="lx-btn-primary" type="submit" [disabled]="busy()">Issue credit note</button></div>
            </form>
          }
          @if (adjust() === 'refund') {
            <form [formGroup]="refundForm" (ngSubmit)="refund(d)" class="mt-3 grid gap-2 sm:grid-cols-4" novalidate>
              <div><label class="lx-label" for="rf-a">Refund (RWF)</label><input id="rf-a" type="number" min="1" class="lx-input" formControlName="amount" /></div>
              <div><label class="lx-label" for="rf-m">Method</label><select id="rf-m" class="lx-input" formControlName="method">@for (m of methods; track m) { <option [value]="m">{{ pretty(m) }}</option> }</select></div>
              <div><label class="lx-label" for="rf-r">Reference</label><input id="rf-r" class="lx-input" formControlName="reference" /></div>
              <div><label class="lx-label" for="rf-d">Refunded on</label><input id="rf-d" type="date" class="lx-input" formControlName="refundedOn" [max]="maxDate" /></div>
              <div class="sm:col-span-4"><label class="lx-label" for="rf-w">Reason</label><input id="rf-w" class="lx-input" maxlength="500" formControlName="reason" /></div>
              <p class="text-xs text-navy/70 sm:col-span-4">Up to {{ rwf(d.refundableAmount ?? 0) }} has been overpaid and can be refunded. Tax withheld is never refunded.</p>
              <div class="sm:col-span-4 flex justify-end"><button class="lx-btn-primary" type="submit" [disabled]="busy()">Record refund</button></div>
            </form>
          }
        }
        @if (d.waitingClaim; as w) {
          <p id="claim-banner" class="mt-4 rounded-lg bg-warning/10 p-3 text-sm" role="status">The client reported a payment of RWF {{ w.amount | number }} on {{ w.paidOn | date: 'mediumDate' }}{{ w.reference ? ' (reference ' + w.reference + ')' : '' }} and it is waiting for you.
            Accept it from <a class="font-medium underline" routerLink="/portal-requests">Client requests</a> rather than entering it again here, unless it is a different payment.</p>
        }
        <div class="mt-4 flex flex-wrap justify-end gap-2">
          @if (d.canIssue) { <button id="iv-edit" class="lx-btn-ghost" type="button" (click)="openEdit(d)">Edit invoice</button> }
          @if (d.canIssue) { <button id="iv-issue" class="lx-btn-primary" type="button" [disabled]="busy()" (click)="issue(d)">Issue invoice</button> }
          @if (d.canRecordPayment) { <button id="py-open" class="lx-btn-primary" type="button" (click)="openPay(d)">Record payment</button> }
          @if (d.canVoid) { <button id="vd-open" class="lx-btn-ghost text-danger" type="button" (click)="openVoid()">Void invoice</button> }
        </div>
      </lx-modal>
    }

    @if (splitOpen()) { <lx-split-payment (closed)="splitOpen.set(false)" (done)="splitDone()" /> }
    @if (payOpen()) {
      @if (detail(); as d) {
        <lx-modal heading="Record payment" (closed)="payOpen.set(false)">
          <form [formGroup]="payForm" (ngSubmit)="pay(d)" class="grid gap-3 sm:grid-cols-2" novalidate>
            <p class="text-sm sm:col-span-2"><strong>{{ d.summary.invoiceNumber }}</strong> - {{ d.summary.clientName }}. Balance {{ rwf(d.summary.balance) }}.</p>
            @if (d.waitingClaim; as w) {
              <p id="claim-in-pay" class="rounded-lg bg-warning/10 p-3 text-sm sm:col-span-2" role="status">The client reported RWF {{ w.amount | number }}{{ w.reference ? ', reference ' + w.reference : '' }}. If this is that payment, use the same reference and it will be marked as confirmed; otherwise it stays waiting.</p>
            }
            <div><label class="lx-label" for="py-a">Amount (RWF)</label><input id="py-a" type="number" min="1" class="lx-input" formControlName="amount" /></div>
            <div><label class="lx-label" for="py-m">Method</label><select id="py-m" class="lx-input" formControlName="method">@for (m of methods; track m) { <option [value]="m">{{ pretty(m) }}</option> }</select></div>
            <div><label class="lx-label" for="py-r">Reference{{ refRequired() ? ' (required)' : ' (optional)' }}</label><input id="py-r" class="lx-input" formControlName="reference" [attr.aria-required]="refRequired()" placeholder="Number on the receipt or statement" (blur)="checkReference()" /></div>
            <div><label class="lx-label" for="py-d">Paid on</label><input id="py-d" type="date" class="lx-input" formControlName="paidOn" [max]="maxDate" [attr.min]="d.summary.issuedOn" /></div>
            <div><label class="lx-label" for="py-w">Tax withheld by client (RWF)</label><input id="py-w" type="number" min="0" class="lx-input" formControlName="withheldAmount" /></div>
            <div><label class="lx-label" for="py-c">Withholding tax certificate no.</label><input id="py-c" class="lx-input" maxlength="100" formControlName="whtCertificate" /></div>
            @if (refUses().length) {
              <p class="rounded-lg bg-warning/10 p-3 text-sm sm:col-span-2" role="status">This reference was already used on invoice {{ refUses()[0].invoiceNumber }} (RWF {{ refUses()[0].amount | number }}, {{ refUses()[0].paidOn }}). Check it is not the same payment entered twice.</p>
            }
            @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger sm:col-span-2" role="alert">{{ formError() }}</p> }
            <div class="flex justify-end gap-2 sm:col-span-2">
              <button class="lx-btn-ghost" type="button" (click)="payOpen.set(false)">Cancel</button>
              @if (overpayAsked()) { <button class="lx-btn-ghost" type="button" [disabled]="busy()" (click)="keepExtraInTrust(d)">Pay the invoice and keep the extra in trust</button> }
              @if (duplicateAsked()) { <button class="lx-btn-ghost" type="button" [disabled]="busy()" (click)="recordAnyway(d)">It is a different payment - record it</button> }
              <button class="lx-btn-primary" type="submit" [disabled]="busy()">Save</button>
            </div>
          </form>
        </lx-modal>
      }
    }

    @if (voidOpen()) {
      @if (detail(); as d) {
        <lx-modal heading="Void invoice" (closed)="voidOpen.set(false)">
          <form (submit)="$event.preventDefault(); voidIt(d)" class="space-y-3" novalidate>
            <p class="text-sm"><strong>{{ d.summary.invoiceNumber || 'Draft invoice' }}</strong> - {{ d.summary.clientName }}</p>
            <p class="text-xs text-navy/70">Cancels the invoice and frees its time and expenses to be billed again. It cannot be undone; to bill the client, create a new invoice.</p>
            <div><label class="lx-label" for="vd-r">Reason</label>
              <select id="vd-r" class="lx-input" (change)="voidChoice.set($any($event.target).value)">
                <option value="" [selected]="!voidChoice()">Choose a reason</option>
                @for (g of voidGroups; track g.group) { <optgroup [label]="g.group">@for (o of g.reasons; track o) { <option [value]="o" [selected]="voidChoice() === o">{{ o }}</option> }</optgroup> }
              </select></div>
            <div><label class="lx-label" for="vd-d">Details {{ voidChoice() === OTHER ? '' : '(optional)' }}</label>
              <input id="vd-d" class="lx-input" maxlength="300" placeholder="e.g. reissued as LEX-2026-0012" [value]="voidReason()" (input)="voidReason.set($any($event.target).value)" /></div>
            @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
            <div class="flex justify-end gap-2">
              <button class="lx-btn-ghost" type="button" (click)="voidOpen.set(false)">Cancel</button>
              <button class="lx-btn-primary" type="submit" [disabled]="busy()">Save</button>
            </div>
          </form>
        </lx-modal>
      }
    }

    @if (mode() === 'invoice') {
      <lx-modal [heading]="editingId() ? 'Edit invoice' : 'New invoice'" [wide]="true" (closed)="mode.set(null)">
        <form [formGroup]="invForm" (ngSubmit)="createInvoice()" class="space-y-3" novalidate>
          <div><label class="lx-label" for="iv-cs">Client</label>
            @if (pickedClientLabel()) {
              <div class="flex items-center justify-between gap-3 rounded-lg border border-navy/15 bg-soft px-3 py-2 text-sm"><span class="font-medium">{{ pickedClientLabel() }}</span>@if (!lockedLines().length) { <button type="button" class="text-slate-brand underline" (click)="changeClient()">Change client</button> }</div>
            } @else {
              <input id="iv-cs" class="lx-input" type="search" autocomplete="off" placeholder="Search clients by name, reference or email" [value]="clientQuery()" (input)="searchClients($any($event.target).value)" />
              <ul class="mt-1 max-h-56 overflow-y-auto rounded-lg border border-navy/10" role="listbox" aria-label="Clients">
                @for (c of clients(); track c.id) { <li><button type="button" role="option" class="block w-full px-3 py-2 text-left text-sm hover:bg-soft" (click)="pickClient(c)">{{ c.displayName }} <span class="text-navy/70">({{ c.reference }})</span></button></li> }
                @empty { <li class="px-3 py-2 text-sm text-navy/70">No clients found.</li> }
              </ul>
            }</div>
          <div><label class="lx-label" for="iv-m">Matter (optional)</label>
            <select id="iv-m" class="lx-input" formControlName="matterId" (change)="loadUnbilled()" [attr.disabled]="lockedLines().length ? '' : null"><option value="">No matter - the client in general</option>
              @for (m of clientMatters(); track m.id) { <option [value]="m.id">{{ m.reference }} - {{ m.title }}</option> }</select></div>
          @if (unbilledTime().length || unbilledExp().length) {
            <fieldset><legend class="lx-label">Unbilled work to include</legend>
              <div class="max-h-40 space-y-1 overflow-y-auto rounded-lg border border-navy/10 p-2 text-sm">
                @for (t of unbilledTime(); track t.id) { <label class="flex items-center gap-2"><input type="checkbox" [checked]="pickedTime().has(t.id)" (change)="pick(pickedTime, t.id)" /> {{ t.workDate }} {{ t.userName }} - {{ t.description }} ({{ t.hours }}h, {{ rwf(t.amount) }})</label> }
                @for (e of unbilledExp(); track e.id) { <label class="flex items-center gap-2"><input type="checkbox" [checked]="pickedExp().has(e.id)" (change)="pick(pickedExp, e.id)" /> {{ e.incurredOn }} Expense - {{ e.description }} ({{ rwf(e.amount) }})</label> }
              </div></fieldset>
          } @else if (invForm.controls.matterId.value) { <p class="text-sm text-navy/70">No unbilled time or expenses on this matter. You can add a manual line below.</p> }
          @if (lockedLines().length) {
            <fieldset><legend class="lx-label">Time and expenses already on this invoice</legend>
              <ul class="rounded-lg border border-navy/10 p-2 text-sm">@for (l of lockedLines(); track l.lineNo) { <li class="flex justify-between gap-3"><span>{{ l.description }}</span><span class="tabular-nums">{{ rwf(l.amount) }}</span></li> }</ul>
              <p class="mt-1 text-xs text-navy/70">These stay on the invoice, so the client and matter cannot change.</p></fieldset>
          }
          <fieldset><legend class="lx-label">Lines you add yourself</legend>
            <div class="hidden gap-2 text-xs text-navy/70 sm:grid sm:grid-cols-[1fr_6rem_9rem_5rem]"><span>Description</span><span>Quantity</span><span>Unit amount (RWF)</span><span></span></div>
            @for (l of lines(); track $index; let i = $index) {
              <div class="mb-2 grid gap-2 sm:grid-cols-[1fr_6rem_9rem_5rem]">
                <input class="lx-input" [attr.aria-label]="'Description of line ' + (i + 1)" placeholder="Description, e.g. Fixed fee" [value]="l.description" (input)="setLine(i, 'description', $any($event.target).value)" />
                <input type="number" min="0.01" step="0.01" class="lx-input" [attr.aria-label]="'Quantity of line ' + (i + 1)" [value]="l.quantity" (input)="setLine(i, 'quantity', +$any($event.target).value)" />
                <input type="number" min="0" class="lx-input" [attr.aria-label]="'Unit amount of line ' + (i + 1)" [value]="l.unit" (input)="setLine(i, 'unit', +$any($event.target).value)" />
                @if (lines().length > 1) { <button type="button" class="lx-btn-ghost" (click)="removeLine(i)" [attr.aria-label]="'Remove line ' + (i + 1)">Remove</button> }
              </div>
            }
            <button type="button" class="lx-btn-ghost" (click)="addLine()">Add another line</button>
          </fieldset>
          <div class="grid gap-2 sm:grid-cols-2">
            <div><label class="lx-label" for="iv-t">Tax rate %</label><input id="iv-t" type="number" min="0" max="100" class="lx-input" formControlName="taxRate" /></div>
            <div><label class="lx-label" for="iv-due">Due date</label><input id="iv-due" type="date" class="lx-input" formControlName="dueDate" /></div>
          </div>
          @let t = totals();
          <div class="rounded-lg border border-navy/10 bg-soft p-3 text-sm" aria-live="polite">
            <p class="lx-label">What the client will pay</p>
            <dl class="grid grid-cols-[1fr_auto] gap-x-6 gap-y-1 tabular-nums">
              <dt>Amount before tax</dt><dd class="text-right">{{ rwf(t.subtotal) }}</dd>
              <dt>Tax ({{ t.rate }}%)</dt><dd class="text-right">{{ rwf(t.tax) }}</dd>
              <dt class="font-semibold">Total to pay</dt><dd class="text-right font-semibold">{{ rwf(t.total) }}</dd>
              @if (canPay() && !editingId()) {
                <dt>Already paid</dt><dd class="text-right">{{ rwf(t.paid) }}</dd>
                <dt class="font-semibold">Still to pay</dt><dd class="text-right font-semibold" [class.text-danger]="t.over">{{ rwf(t.left) }}</dd>
              }
            </dl>
            <p class="mt-1 text-xs text-navy/70">Calculated from the rate you enter. The client can pay the rest in instalments: record each payment on the invoice as it arrives.</p>
          </div>
          @if (canPay() && !editingId()) {
            <fieldset class="rounded-lg border border-navy/10 p-3"><legend class="lx-label px-1">Money already received (optional)</legend>
              <div class="grid gap-2 sm:grid-cols-2">
                <div><label class="lx-label" for="iv-paid">Amount already paid (RWF)</label><input id="iv-paid" type="number" min="0" class="lx-input" formControlName="paidNow" /></div>
                <div><label class="lx-label" for="iv-pm">How was it paid?</label><select id="iv-pm" class="lx-input" formControlName="paidMethod">@for (m of methods; track m) { <option [value]="m">{{ pretty(m) }}</option> }</select></div>
                <div><label class="lx-label" for="iv-pd">Date paid</label><input id="iv-pd" type="date" class="lx-input" formControlName="paidOn" [max]="maxDate" /></div>
                <div><label class="lx-label" for="iv-pr">Reference</label><input id="iv-pr" class="lx-input" formControlName="paidReference" placeholder="Transaction or receipt number" /></div>
              </div>
              <p class="mt-2 text-xs text-navy/70">If you enter an amount, the invoice is issued now and the payment is recorded, so it shows as partly paid with the balance left.</p>
            </fieldset>
          }
          @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="mode.set(null)">Cancel</button><button class="lx-btn-primary" type="submit" [disabled]="busy()">{{ editingId() ? 'Save changes' : 'Create draft' }}</button></div>
        </form>
      </lx-modal>
    }

    @if (mode() === 'time') {
      <lx-modal heading="Log time" (closed)="mode.set(null)">
        <form [formGroup]="timeForm" (ngSubmit)="saveTime()" class="space-y-3" novalidate>
          <div><label class="lx-label" for="tm-m">Matter</label><select id="tm-m" class="lx-input" formControlName="matterId"><option value="">Choose a matter</option>@for (m of matters(); track m.id) { <option [value]="m.id">{{ m.reference }} - {{ m.title }}</option> }</select></div>
          <div class="grid gap-2 sm:grid-cols-3">
            <div><label class="lx-label" for="tm-d">Date</label><input id="tm-d" type="date" class="lx-input" formControlName="workDate" /></div>
            <div><label class="lx-label" for="tm-h">Hours</label><input id="tm-h" type="number" step="0.25" min="0.25" max="24" class="lx-input" formControlName="hours" /></div>
            <div><label class="lx-label" for="tm-r">Hourly rate (RWF)</label><input id="tm-r" type="number" min="0" class="lx-input" formControlName="hourlyRate" /></div>
          </div>
          <div><label class="lx-label" for="tm-x">What was done</label><input id="tm-x" class="lx-input" formControlName="description" /></div>
          <label class="flex items-center gap-2 text-sm"><input type="checkbox" formControlName="billable" /> Billable</label>
          @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="mode.set(null)">Cancel</button><button class="lx-btn-primary" type="submit" [disabled]="busy()">Save</button></div>
        </form>
      </lx-modal>
    }

    @if (mode() === 'expense') {
      <lx-modal heading="Add expense" (closed)="mode.set(null)">
        <form [formGroup]="expForm" (ngSubmit)="saveExpense()" class="space-y-3" novalidate>
          <div><label class="lx-label" for="ex-m">Matter</label><select id="ex-m" class="lx-input" formControlName="matterId"><option value="">Firm overhead (no matter)</option>@for (m of matters(); track m.id) { <option [value]="m.id">{{ m.reference }} - {{ m.title }}</option> }</select></div>
          <div class="grid gap-2 sm:grid-cols-2">
            <div><label class="lx-label" for="ex-d">Date</label><input id="ex-d" type="date" class="lx-input" formControlName="incurredOn" /></div>
            <div><label class="lx-label" for="ex-a">Amount (RWF)</label><input id="ex-a" type="number" min="1" class="lx-input" formControlName="amount" /></div>
          </div>
          <div><label class="lx-label" for="ex-x">Description</label><input id="ex-x" class="lx-input" formControlName="description" /></div>
          <label class="flex items-center gap-2 text-sm"><input type="checkbox" formControlName="billable" /> Billable to the client</label>
          @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="mode.set(null)">Cancel</button><button class="lx-btn-primary" type="submit" [disabled]="busy()">Save</button></div>
        </form>
      </lx-modal>
    }
  `,
})
export class BillingPage {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly rwf = rwf;
  protected readonly statuses = ['DRAFT', 'ISSUED', 'PARTIALLY_PAID', 'PAID', 'CREDITED', 'VOID'];
  protected readonly methods = PAYMENT_METHODS;
  protected readonly summary = signal<BillingSummary | null>(null);
  protected readonly detail = signal<InvoiceDetail | null>(null);
  protected readonly matters = signal<MatterSummary[]>([]);
  protected readonly clients = signal<ClientSummary[]>([]);
  protected readonly clientQuery = signal('');
  protected readonly editingId = signal<string | null>(null);
  protected readonly lockedLines = signal<InvoiceItem[]>([]);
  protected readonly lines = signal<{ description: string; quantity: number; unit: number }[]>([{ description: '', quantity: 1, unit: 0 }]);
  private editNotes: string | null = null;
  protected readonly pickedClientLabel = signal('');
  protected readonly clientMatters = signal<MatterSummary[]>([]);
  private clientTimer: ReturnType<typeof setTimeout> | undefined;
  protected readonly unbilledTime = signal<TimeEntryItem[]>([]);
  protected readonly unbilledExp = signal<ExpenseItem[]>([]);
  protected readonly pickedTime = signal<Set<string>>(new Set());
  protected readonly pickedExp = signal<Set<string>>(new Set());
  protected readonly status = signal('');
  protected readonly mode = signal<'invoice' | 'time' | 'expense' | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly exporting = signal(false);
  protected readonly flash = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly voidReason = signal('');
  protected readonly voidChoice = signal('');
  protected readonly voidOpen = signal(false);
  protected readonly payOpen = signal(false);
  protected readonly splitOpen = signal(false);
  protected splitDone(): void { this.notice.set('The payment was shared over the invoices.'); this.load(); this.refreshSummary(); }
  protected readonly voidGroups = VOID_REASONS;
  protected readonly OTHER = OTHER_REASON;
  protected readonly canInvoice = computed(() => this.auth.hasAny(['BILLING_WRITE']));
  protected readonly canReverse = computed(() => this.auth.hasAny(['PAYMENT_RECORD']));
  /** The payment being reversed (its id), while the person types the reason. */
  protected readonly reversing = signal<string | null>(null);
  protected readonly reverseReason = signal('');
  protected readonly canExpense = computed(() => this.auth.hasAny(['EXPENSE_WRITE']));
  protected readonly canLogTime = computed(() => this.auth.hasAny(['MATTER_WRITE']));

  private readonly today = () => new Date().toISOString().slice(0, 10);
  /** The latest date a payment or refund may carry; the server refuses anything later. */
  protected readonly maxDate = this.today();
  protected readonly payForm = this.fb.group({ amount: [0, [Validators.required, Validators.min(1)]], method: ['MOBILE_MONEY'], reference: [''], paidOn: [this.today()], withheldAmount: [0], whtCertificate: [''] });
  protected readonly adjust = signal<'credit' | 'refund' | null>(null);
  protected readonly creditForm = this.fb.group({ amount: [0, [Validators.required, Validators.min(1)]], reason: ['', Validators.required] });
  protected readonly refundForm = this.fb.group({ amount: [0, [Validators.required, Validators.min(1)]], method: ['BANK_TRANSFER'], reference: [''], refundedOn: [this.today()], reason: ['', Validators.required] });
  protected readonly invForm = this.fb.group({ clientId: ['', Validators.required], matterId: [''], taxRate: [0], dueDate: [''],
    paidNow: [0], paidMethod: ['MOBILE_MONEY'], paidOn: [this.today()], paidReference: [''] });
  protected readonly canPay = computed(() => this.auth.hasAny(['PAYMENT_RECORD']));
  protected readonly timeForm = this.fb.group({ matterId: ['', Validators.required], workDate: [this.today()], hours: [1, [Validators.required, Validators.min(0.01)]], hourlyRate: [0, Validators.required], description: ['', Validators.required], billable: [true] });
  protected readonly expForm = this.fb.group({ matterId: [''], incurredOn: [this.today()], amount: [0, [Validators.required, Validators.min(1)]], description: ['', Validators.required], billable: [true] });

  constructor() {
    this.load();
    // Opened from the global search with ?invoice=<id>.
    const wanted = inject(ActivatedRoute, { optional: true })?.snapshot.queryParamMap.get('invoice');
    if (wanted) this.view(wanted);
    if (this.auth.hasAny(['REPORT_FINANCE', 'BILLING_WRITE'])) {
      this.api.get<BillingSummary>('/billing/summary').subscribe({ next: (s) => this.summary.set(s), error: () => undefined });
    }
  }

  protected badge(s: string): string { return STATUS_BADGE[s] ?? 'lx-badge-neutral'; }
  protected setStatus(s: string): void { this.status.set(s); this.paging.goto(0); this.load(); }
  protected goPage(p: number): void { this.paging.goto(p); this.load(); }
  protected setSize(n: number): void { this.paging.setSize(n); this.load(); }

  /** The invoices the status filter and search box match (up to 5000), as a spreadsheet. */
  protected exportInvoices(ext: 'csv' | 'pdf'): void {
    this.exporting.set(true);
    downloadFile(this.api, `/exports/invoices.${ext}`, { status: this.status(), q: this.paging.query() }, `invoices.${ext}`,
      (e) => { this.exporting.set(false); this.error.set(e); });
  }

  private loadTicket = 0;

  private load(): void {
    const ticket = ++this.loadTicket;
    const status = this.status() ? `status=${this.status()}&` : '';
    this.api.get<PageResult<InvoiceSummary>>(`/billing/invoices/page?${status}${this.paging.params()}`).subscribe({
      // an answer to an older request must not replace a newer one
      next: (p) => { if (ticket === this.loadTicket) { this.paging.apply(p); this.error.set(null); } },
      error: (e) => { if (ticket === this.loadTicket) this.error.set(errorMessage(e)); },
    });
  }

  /** The server searches clients by name, reference or email, so the picker works however many clients there are. */
  private loadClients(q: string): void {
    this.api.get<PageResponse<ClientSummary>>('/clients?size=20' + (q ? '&q=' + encodeURIComponent(q) : '')).subscribe({ next: (p) => this.clients.set(p.items), error: () => this.clients.set([]) });
  }

  protected searchClients(q: string): void {
    this.clientQuery.set(q);
    clearTimeout(this.clientTimer);
    this.clientTimer = setTimeout(() => this.loadClients(q.trim()), 250);
  }

  protected pickClient(c: ClientSummary): void {
    this.invForm.controls.clientId.setValue(c.id);
    this.invForm.controls.matterId.setValue('');
    this.pickedClientLabel.set(c.displayName + ' (' + c.reference + ')');
    this.clientMatters.set([]);
    this.api.get<PageResponse<MatterSummary>>('/matters?size=100&client=' + c.id).subscribe({ next: (p) => this.clientMatters.set(p.items), error: () => undefined });
    this.loadUnbilled();
  }

  protected changeClient(): void {
    this.invForm.controls.clientId.setValue('');
    this.invForm.controls.matterId.setValue('');
    this.pickedClientLabel.set('');
    this.clientMatters.set([]);
    this.loadUnbilled();
  }

  private ensureMatters(): void {
    if (!this.matters().length) this.api.get<PageResponse<MatterSummary>>('/matters?size=100').subscribe({ next: (p) => this.matters.set(p.items), error: () => undefined });
  }

  /** The server pages and searches; typing in the search box reloads shortly after the last keystroke. */
  protected readonly paging = new ServerPaging<InvoiceSummary>(() => this.load());

  /** What the row menu offers: only what the invoice's status and the user's permissions allow. */
  protected rowActions(i: InvoiceSummary): RowAction[] {
    const st = i.status;
    const write = this.auth.hasAny(['BILLING_WRITE']);
    const pay = this.auth.hasAny(['PAYMENT_RECORD']);
    const a: RowAction[] = [{ id: 'view', label: 'View invoice', icon: 'eye' }];
    if (st === 'DRAFT' && write) a.push({ id: 'edit', label: 'Edit invoice', icon: 'edit' }, { id: 'issue', label: 'Issue invoice', icon: 'check' });
    if ((st === 'ISSUED' || st === 'PARTIALLY_PAID') && pay) a.push({ id: 'pay', label: 'Record payment', icon: 'coins' });
    if (st !== 'DRAFT') a.push({ id: 'pdf', label: 'Download PDF', icon: 'download' });
    if (['ISSUED', 'PARTIALLY_PAID', 'PAID'].includes(st) && write) a.push({ id: 'credit', label: 'Issue credit note', icon: 'receipt' });
    if (['PAID', 'CREDITED'].includes(st) && pay) a.push({ id: 'refund', label: 'Record refund', icon: 'refresh' });
    if (i.matterId) a.push({ id: 'matter', label: 'Open matter', icon: 'briefcase', link: ['/matters', i.matterId], separator: true });
    if (i.clientId) a.push({ id: 'client', label: 'Open client', icon: 'users', link: ['/clients', i.clientId] });
    if (st !== 'DRAFT' && i.invoiceNumber) a.push({ id: 'copy', label: 'Copy invoice number', icon: 'document' });
    if ((st === 'DRAFT' || st === 'ISSUED') && write) a.push({ id: 'void', label: 'Void invoice', icon: 'ban', danger: true, separator: true });
    return a;
  }

  protected rowAction(i: InvoiceSummary, id: string): void {
    this.flash.set(null);
    this.error.set(null);
    switch (id) {
      case 'view': this.view(i.id); break;
      case 'pdf':
        this.api.blob(`/billing/invoices/${i.id}/pdf`).subscribe({ next: (r) => saveBlob(r.body as Blob, `invoice-${i.invoiceNumber}.pdf`), error: (e) => this.error.set(errorMessage(e)) });
        break;
      case 'copy':
        navigator.clipboard?.writeText(i.invoiceNumber ?? '').then(() => this.flash.set(`Copied ${i.invoiceNumber}.`), () => this.error.set('Your browser did not allow copying.'));
        break;
      case 'edit': case 'issue': case 'pay': case 'credit': case 'refund': case 'void': this.view(i.id, id); break;
    }
  }

  /** After the details open, take the person straight to the part of the form for what they picked. */
  private applyIntent(d: InvoiceDetail, intent: string): void {
    const can: Record<string, [boolean | undefined, string, string]> = {
      edit: [d.canIssue, '#iv-issue', 'Only a draft invoice can be edited. Correct an issued invoice with a credit note.'],
      issue: [d.canIssue, '#iv-issue', 'This invoice cannot be issued.'],
      pay: [d.canRecordPayment, '#py-a', 'This invoice cannot take a payment.'],
      credit: [d.canCredit, '#cn-a', 'A credit note cannot be issued for this invoice.'],
      refund: [d.canRefund, '#rf-a', 'There is nothing to refund on this invoice.'],
      void: [d.canVoid, '#vd-r', 'This invoice cannot be voided.'],
    };
    const [allowed, selector, why] = can[intent];
    if (!allowed) { this.formError.set(why); return; }
    if (intent === 'edit') { this.openEdit(d); return; }
    if (intent === 'pay') this.openPay(d);
    if (intent === 'void') this.openVoid();
    if (intent === 'credit') this.adjust.set('credit');
    if (intent === 'refund') { this.adjust.set('refund'); this.refundForm.patchValue({ amount: d.refundableAmount ?? 0 }); }
    setTimeout(() => (document.querySelector(selector) as HTMLElement | null)?.focus());
  }

  protected view(id: string, intent?: string): void {
    this.formError.set(null);
    this.notice.set(null);
    this.voidReason.set('');
    this.voidChoice.set('');
    this.api.get<InvoiceDetail>(`/billing/invoices/${id}`).subscribe({
      next: (d) => { this.detail.set(d); this.duplicateAsked.set(false); this.confirmDuplicate.set(false); this.refUses.set([]); this.payForm.reset({ amount: d.summary.balance, method: 'MOBILE_MONEY', reference: '', paidOn: this.today(), withheldAmount: 0, whtCertificate: '' }); this.adjust.set(null); if (intent) this.applyIntent(d, intent); },
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  private after(d: InvoiceDetail): void { this.payOpen.set(false); this.notice.set(null); this.busy.set(false); this.detail.set(d); this.formError.set(null); this.load(); this.refreshSummary(); }
  private refreshSummary(): void {
    if (this.summary()) this.api.get<BillingSummary>('/billing/summary').subscribe((s) => this.summary.set(s));
  }
  /** Credit notes, refunds and voids may wait for approval; say so instead of pretending they happened. */
  private outcome(o: ActionOutcome): void {
    this.voidOpen.set(false);
    if (o.invoice) { this.after(o.invoice); return; }
    this.busy.set(false);
    this.formError.set(null);
    this.notice.set('Sent for approval. It takes effect once someone else approves it; follow it under Approvals.');
  }
  private fail(e: unknown): void { this.busy.set(false); this.formError.set(errorMessage(e)); }

  protected issue(d: InvoiceDetail): void {
    this.busy.set(true);
    this.api.post<InvoiceDetail>(`/billing/invoices/${d.summary.id}/issue`).subscribe({ next: (r) => this.after(r), error: (e) => this.fail(e) });
  }
  protected openPay(d: InvoiceDetail): void {
    this.formError.set(null);
    this.payForm.patchValue({ amount: d.summary.balance });
    this.payOpen.set(true);
  }
  protected openVoid(): void { this.formError.set(null); this.voidChoice.set(''); this.voidReason.set(''); this.voidOpen.set(true); }

  protected voidIt(d: InvoiceDetail): void {
    const choice = this.voidChoice();
    const details = this.voidReason().trim();
    if (!choice) { this.formError.set('Choose a reason for voiding.'); return; }
    if (choice === OTHER_REASON && !details) { this.formError.set('Describe the reason for voiding.'); return; }
    const reason = choice === OTHER_REASON ? details : details ? `${choice}: ${details}` : choice;
    this.busy.set(true);
    this.api.post<ActionOutcome>(`/billing/invoices/${d.summary.id}/void`, { reason }).subscribe({ next: (r) => this.outcome(r), error: (e) => this.fail(e) });
  }

  /** One idempotency key per form submission attempt: a retry after a timeout cannot record twice. */
  private payKey: string | null = null;
  /** Methods that leave a trace at the bank or operator; the server needs the reference for these. */
  /** Where the typed reference was used before, shown under the field. */
  protected readonly refUses = signal<{ invoiceNumber: string; amount: number; paidOn: string }[]>([]);
  protected checkReference(): void {
    const ref = (this.payForm.controls.reference.value ?? '').trim();
    if (!ref) { this.refUses.set([]); return; }
    this.api.get<{ invoiceNumber: string; amount: number; paidOn: string }[]>('/billing/payments/reference-check?reference=' + encodeURIComponent(ref))
      .subscribe({ next: (u) => this.refUses.set(u), error: () => this.refUses.set([]) });
  }
  protected readonly traceable = ['BANK_TRANSFER', 'MOBILE_MONEY', 'CARD', 'CHEQUE'];
  protected refRequired(): boolean { return this.traceable.includes(this.payForm.controls.method.value ?? ''); }
  protected pay(d: InvoiceDetail): void {
    const v = this.payForm.getRawValue();
    const withheld = Math.round(v.withheldAmount || 0);
    if (this.payForm.invalid || (v.amount < 1 && withheld < 1)) { this.formError.set('Enter the amount received or the tax withheld.'); return; }
    if (withheld > 0 && !v.whtCertificate.trim()) { this.formError.set('Enter the withholding tax certificate number.'); return; }
    const dateProblem = this.paymentDateProblem(v.paidOn, d.summary.issuedOn);
    if (dateProblem) { this.formError.set(dateProblem); return; }
    if (this.refRequired() && !(v.reference ?? '').trim()) { this.formError.set('Enter the reference from the receipt or statement so this payment can be matched.'); return; }
    this.payKey ??= crypto.randomUUID();
    this.busy.set(true);
    this.api.post<InvoiceDetail>(`/billing/invoices/${d.summary.id}/payments`, {
      amount: Math.round(v.amount), withheldAmount: withheld, whtCertificate: withheld > 0 ? v.whtCertificate.trim() : null,
      method: v.method, reference: v.reference || null, paidOn: v.paidOn, idempotencyKey: this.payKey,
      confirmDuplicate: this.confirmDuplicate(), excessToTrust: this.keepExcess(),
    }).subscribe({
      next: (r) => { this.payKey = null; this.confirmDuplicate.set(false); this.keepExcess.set(false); this.overpayAsked.set(false); this.duplicateAsked.set(false); this.refUses.set([]); this.after(r); this.payForm.reset({ amount: r.summary.balance, method: 'MOBILE_MONEY', reference: '', paidOn: this.today(), withheldAmount: 0, whtCertificate: '' }); },
      error: (e) => {
        const code = e instanceof HttpErrorResponse ? (e.error as { error?: { code?: string } } | null)?.error?.code : undefined;
        this.duplicateAsked.set(code === 'DUPLICATE_REFERENCE');
        this.overpayAsked.set(code === 'OVERPAYMENT' && v.amount > d.summary.balance - withheld);
        this.fail(e);
      },
    });
  }

  /** The server said the reference was used before; the person may confirm it is a different payment. */
  protected readonly duplicateAsked = signal(false);
  protected readonly confirmDuplicate = signal(false);
  protected recordAnyway(d: InvoiceDetail): void { this.confirmDuplicate.set(true); this.pay(d); }

  /** The cash received is more than the invoice needs; the person may keep the extra in the client trust account. */
  protected readonly overpayAsked = signal(false);
  protected readonly keepExcess = signal(false);
  protected keepExtraInTrust(d: InvoiceDetail): void { this.keepExcess.set(true); this.pay(d); }

  /** The same rules the server enforces, so the person sees them before sending. */
  paymentDateProblem(paidOn: string, issuedOn: string | null | undefined): string | null {
    if (!paidOn) return 'Enter the date the money was received.';
    if (paidOn > this.maxDate) return 'The payment date cannot be in the future.';
    if (issuedOn && paidOn < issuedOn) return 'The payment date is before the invoice was issued on ' + issuedOn + '.';
    return null;
  }

  protected credit(d: InvoiceDetail): void {
    const v = this.creditForm.getRawValue();
    if (this.creditForm.invalid) { this.formError.set('Enter the credit amount and the reason.'); return; }
    this.busy.set(true);
    this.api.post<ActionOutcome>(`/billing/invoices/${d.summary.id}/credit-notes`, { amount: Math.round(v.amount), reason: v.reason.trim() }).subscribe({
      next: (r) => { this.outcome(r); this.adjust.set(null); this.creditForm.reset({ amount: 0, reason: '' }); },
      error: (e) => this.fail(e),
    });
  }

  protected openProof(d: InvoiceDetail, p: { id: string }, f: { id: string; filename: string }): void {
    this.api.blob(`/billing/invoices/${d.summary.id}/payments/${p.id}/proofs/${f.id}`).subscribe({ next: (r) => saveBlob(r.body as Blob, f.filename), error: (e) => this.fail(e) });
  }

  protected addProof(d: InvoiceDetail, p: { id: string }, ev: Event): void {
    const input = ev.target as HTMLInputElement;
    const file = input.files?.[0];
    if (!file) return;
    const form = new FormData();
    form.append('file', file);
    this.busy.set(true);
    this.api.upload<InvoiceDetail>(`/billing/invoices/${d.summary.id}/payments/${p.id}/proofs`, form).subscribe({
      next: (r) => { input.value = ''; this.after(r); },
      error: (e) => { input.value = ''; this.fail(e); },
    });
  }

  protected receipt(d: InvoiceDetail, p: { id: string; receiptNumber?: string }): void {
    this.api.blob(`/billing/invoices/${d.summary.id}/payments/${p.id}/receipt.pdf`).subscribe({
      next: (r) => saveBlob(r.body as Blob, `${p.receiptNumber ?? 'receipt'}.pdf`), error: (e) => this.fail(e),
    });
  }

  protected startReverse(paymentId: string): void { this.reverseReason.set(''); this.formError.set(null); this.reversing.set(paymentId); }
  protected reversePayment(d: InvoiceDetail, paymentId: string): void {
    const reason = this.reverseReason().trim();
    if (!reason) { this.formError.set('Say why the payment is being reversed.'); return; }
    this.busy.set(true);
    this.api.post<ActionOutcome>(`/billing/invoices/${d.summary.id}/payments/${paymentId}/reverse`, { reason }).subscribe({
      next: (r) => { this.reversing.set(null); this.reverseReason.set(''); this.outcome(r); },
      error: (e) => this.fail(e),
    });
  }

  /** Like payments, a refund carries one key per attempt so a retry cannot record it twice. */
  private refundKey: string | null = null;
  protected refund(d: InvoiceDetail): void {
    const v = this.refundForm.getRawValue();
    if (this.refundForm.invalid) { this.formError.set('Enter the refund amount and the reason.'); return; }
    this.refundKey ??= crypto.randomUUID();
    this.busy.set(true);
    this.api.post<ActionOutcome>(`/billing/invoices/${d.summary.id}/refunds`, {
      amount: Math.round(v.amount), method: v.method, reference: v.reference || null, refundedOn: v.refundedOn, reason: v.reason.trim(), idempotencyKey: this.refundKey,
    }).subscribe({
      next: (r) => { this.refundKey = null; this.outcome(r); this.adjust.set(null); this.refundForm.reset({ amount: 0, method: 'BANK_TRANSFER', reference: '', refundedOn: this.today(), reason: '' }); },
      error: (e) => this.fail(e),
    });
  }

  protected openInvoice(): void {
    this.editingId.set(null); this.editNotes = null; this.lockedLines.set([]); this.lines.set([{ description: '', quantity: 1, unit: 0 }]);
    this.pickedClientLabel.set(''); this.clientMatters.set([]); this.clientQuery.set(''); this.invForm.reset({ clientId: '', matterId: '', taxRate: 0, dueDate: '', paidNow: 0, paidMethod: 'MOBILE_MONEY', paidOn: this.today(), paidReference: '' });
    this.unbilledTime.set([]); this.unbilledExp.set([]); this.pickedTime.set(new Set()); this.pickedExp.set(new Set());
    this.formError.set(null); this.loadClients(''); this.mode.set('invoice');
  }
  protected pick(sig: typeof this.pickedTime, id: string): void {
    const s = new Set(sig()); if (s.has(id)) s.delete(id); else s.add(id); sig.set(s);
  }
  protected loadUnbilled(): void {
    const m = this.invForm.controls.matterId.value;
    this.pickedTime.set(new Set()); this.pickedExp.set(new Set());
    if (!m) { this.unbilledTime.set([]); this.unbilledExp.set([]); return; }
    this.api.get<TimeEntryItem[]>(`/billing/time-entries?matterId=${m}&unbilled=true`).subscribe({ next: (t) => this.unbilledTime.set(t), error: () => this.unbilledTime.set([]) });
    this.api.get<ExpenseItem[]>(`/billing/expenses?matterId=${m}&unbilled=true`).subscribe({ next: (e) => this.unbilledExp.set(e), error: () => this.unbilledExp.set([]) });
  }
  /** The manual line: a unit amount with no description is still a line (it is called "Professional fees"). */
  private manualLines(): { description: string; quantity: number; unitAmount: number }[] {
    return this.lines().flatMap((l) => {
      const unit = Math.round(Number(l.unit) || 0);
      const description = l.description.trim() || (unit > 0 ? 'Professional fees' : '');
      return description ? [{ description, quantity: Number(l.quantity) || 1, unitAmount: unit }] : [];
    });
  }

  protected addLine(): void { this.lines.update((a) => [...a, { description: '', quantity: 1, unit: 0 }]); }
  protected removeLine(i: number): void { this.lines.update((a) => a.filter((_, n) => n !== i)); }
  protected setLine(i: number, field: 'description' | 'quantity' | 'unit', value: string | number): void {
    this.lines.update((a) => a.map((l, n) => (n === i ? { ...l, [field]: value } : l)));
  }

  /** Opens a draft in the invoice form. Billed time and expenses stay fixed; the rest can be changed. */
  protected openEdit(d: InvoiceDetail): void {
    const n = d.entryLineCount ?? 0;
    this.detail.set(null);
    this.editingId.set(d.summary.id);
    this.editNotes = d.notes ?? null;
    this.lockedLines.set(d.items.slice(0, n));
    const own = d.items.slice(n).map((i) => ({ description: i.description, quantity: i.quantity, unit: i.unitAmount }));
    this.lines.set(own.length ? own : [{ description: '', quantity: 1, unit: 0 }]);
    this.unbilledTime.set([]); this.unbilledExp.set([]); this.pickedTime.set(new Set()); this.pickedExp.set(new Set());
    this.invForm.reset({ clientId: d.summary.clientId ?? '', matterId: d.summary.matterId ?? '', taxRate: d.taxRate, dueDate: d.summary.dueDate ?? '',
      paidNow: 0, paidMethod: 'MOBILE_MONEY', paidOn: this.today(), paidReference: '' });
    this.pickedClientLabel.set(d.summary.clientName);
    this.clientMatters.set([]);
    if (d.summary.clientId) {
      this.api.get<PageResponse<MatterSummary>>('/matters?size=100&client=' + d.summary.clientId).subscribe({ next: (p) => this.clientMatters.set(p.items), error: () => undefined });
    }
    this.formError.set(null);
    this.loadClients('');
    this.loadUnbilled();
    this.mode.set('invoice');
  }

  /** What the form shows while the rate is typed: the same rounding the server applies when it saves. */
  private readonly invValue = toSignal(this.invForm.valueChanges, { initialValue: this.invForm.getRawValue() });
  protected readonly totals = computed(() => this.invTotals());

  protected invTotals(): { subtotal: number; rate: number; tax: number; total: number; paid: number; left: number; over: boolean } {
    this.invValue(); // re-run whenever any field of the form changes
    const v = this.invForm.getRawValue();
    this.lines(); // and whenever a line changes
    const manual = this.manualLines().reduce((s, m) => s + Math.round(m.quantity * m.unitAmount), 0)
      + this.lockedLines().reduce((s, l) => s + l.amount, 0);
    const work = this.unbilledTime().filter((t) => this.pickedTime().has(t.id)).reduce((s, t) => s + t.amount, 0)
      + this.unbilledExp().filter((e) => this.pickedExp().has(e.id)).reduce((s, e) => s + e.amount, 0);
    const subtotal = manual + work;
    const rate = Math.min(100, Math.max(0, Number(v.taxRate) || 0));
    const tax = Math.round((subtotal * rate) / 100);
    const total = subtotal + tax;
    const paid = this.canPay() ? Math.max(0, Math.round(Number(v.paidNow) || 0)) : 0;
    return { subtotal, rate, tax, total, paid, left: total - paid, over: paid > total };
  }

  private invoiceDone(d: InvoiceDetail, problem?: string): void {
    this.busy.set(false); this.mode.set(null); this.load(); this.refreshSummary(); this.detail.set(d);
    if (problem) this.error.set(problem);
  }

  protected createInvoice(): void {
    const v = this.invForm.getRawValue();
    if (!v.clientId) { this.formError.set('Choose the client this invoice is for.'); return; }
    const t = this.invTotals();
    if (t.over) { this.formError.set('The amount already paid is more than the invoice total.'); return; }
    const body = { clientId: v.clientId, matterId: v.matterId || null, taxRate: t.rate, dueDate: v.dueDate || null, timeEntryIds: [...this.pickedTime()], expenseIds: [...this.pickedExp()], items: this.manualLines() };
    this.busy.set(true);
    const editing = this.editingId();
    if (editing) {
      this.api.put<InvoiceDetail>('/billing/invoices/' + editing, { ...body, notes: this.editNotes }).subscribe({ next: (d) => { this.flash.set('Invoice updated.'); this.invoiceDone(d); }, error: (e) => this.fail(e) });
      return;
    }
    this.api.post<InvoiceDetail>('/billing/invoices', body).subscribe({
      next: (d) => {
        if (t.paid < 1) { this.invoiceDone(d); return; }
        // Money already received: a draft cannot take a payment, so issue the invoice, then record what was paid.
        this.api.post<InvoiceDetail>(`/billing/invoices/${d.summary.id}/issue`).subscribe({
          next: (issued) => this.api.post<InvoiceDetail>(`/billing/invoices/${d.summary.id}/payments`, {
            amount: t.paid, withheldAmount: 0, whtCertificate: null, method: v.paidMethod, reference: v.paidReference.trim() || null,
            paidOn: v.paidOn, idempotencyKey: crypto.randomUUID(),
          }).subscribe({
            next: (paid) => this.invoiceDone(paid),
            error: (e) => this.invoiceDone(issued, 'The invoice was issued, but the payment was not recorded: ' + errorMessage(e) + ' Record it from the invoice.'),
          }),
          error: (e) => this.invoiceDone(d, 'The invoice was saved as a draft, but could not be issued, so the payment was not recorded: ' + errorMessage(e)),
        });
      },
      error: (e) => this.fail(e),
    });
  }

  protected openTime(): void { this.timeForm.reset({ matterId: '', workDate: this.today(), hours: 1, hourlyRate: 0, description: '', billable: true }); this.formError.set(null); this.ensureMatters(); this.mode.set('time'); }
  protected saveTime(): void {
    if (this.timeForm.invalid) { this.formError.set('Matter, hours, rate and description are required.'); return; }
    this.busy.set(true);
    this.api.post('/billing/time-entries', { ...this.timeForm.getRawValue(), hourlyRate: Math.round(this.timeForm.getRawValue().hourlyRate) }).subscribe({
      next: () => { this.busy.set(false); this.mode.set(null); }, error: (e) => this.fail(e),
    });
  }

  protected openExpense(): void { this.expForm.reset({ matterId: '', incurredOn: this.today(), amount: 0, description: '', billable: true }); this.formError.set(null); this.ensureMatters(); this.mode.set('expense'); }
  protected saveExpense(): void {
    if (this.expForm.invalid) { this.formError.set('Amount and description are required.'); return; }
    const v = this.expForm.getRawValue();
    this.busy.set(true);
    this.api.post('/billing/expenses', { ...v, matterId: v.matterId || null, amount: Math.round(v.amount) }).subscribe({
      next: () => { this.busy.set(false); this.mode.set(null); }, error: (e) => this.fail(e),
    });
  }
}

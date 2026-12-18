import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { forkJoin } from 'rxjs';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { ClientPaging } from '../../core/ui/client-paging';
import { TableSearch } from '../../core/ui/table-search';
import { Pager } from '../../core/ui/pager';
import { RowMenu } from '../../core/ui/row-menu';
import { AppointmentItem, MessageAttachment, MessageItem, PortalDocument, PortalInvoice, PortalMatter, PortalMe, UploadItem, pretty, rwf } from '../../core/legal-models';
import { LxSelect } from '../../core/ui/lx-select';
import { I18n, TPipe } from '../../core/i18n/i18n';
import { PortalHelp } from './portal-help';
import { PortalAlerts } from './portal-alerts';
import { PortalPay, PaymentClaim } from './portal-pay';
import { LangSwitch } from '../../core/i18n/lang-switch';
import { NotificationBell } from '../notifications/notification-bell';
import { PortalSurvey } from './portal-survey';
import { PortalSign } from './portal-sign';

interface ContactDetails { phone: string | null; email: string | null; address: string | null; city: string | null }
interface ContactMine { current: ContactDetails; pending: { id: string; createdAt: string } | null }

export type PortalTab = 'home' | 'help' | 'sign' | 'details' | 'funds' | 'matters' | 'documents' | 'send' | 'appointments' | 'invoices' | 'messages';
type Tab = PortalTab;

/** Which portal section a notification from the firm belongs to. */
export function tabForNotification(kind: string): PortalTab {
  switch (kind) {
    case 'PORTAL_MESSAGE': return 'messages';
    case 'MATTER_UPDATE': return 'matters';
    case 'DOCUMENT_REQUEST': return 'send';
    case 'SIGNATURE_REQUEST': return 'sign';
    case 'DOCUMENT_SHARED': case 'PORTAL_UPLOAD_REVIEWED': return 'documents';
    case 'CONTACT_CHANGE_ANSWERED': return 'details';
    case 'APPOINTMENT_ANSWERED': case 'APPOINTMENT_CANCELLED': return 'appointments';
    case 'INVOICE_ISSUED': case 'PAYMENT_RECEIVED': case 'PAYMENT_CLAIM_ACCEPTED': case 'PAYMENT_CLAIM_REJECTED': return 'invoices';
    default: return 'home';
  }
}

/** The client's own view: their matters (status only), documents the firm shared, issued invoices and messages. */
interface PortalHome {
  nextAppointment: { topic: string; startsAt: string; durationMinutes: number; location: string | null; eventId?: string | null } | null;
  unreadMessages: number; unpaidInvoices: number; overdueInvoices: number; balanceDue: number;
  newDocuments: number; pendingUploads: number; pendingAppointments: number; activeMatters: number;
  paidTotal?: number; lastPayment?: { amount: number; paidOn: string; invoiceNumber: string } | null;
  waitingPayments?: number; waitingPaymentAmount?: number;
}

@Component({
  selector: 'lx-portal',
  imports: [PortalHelp, PortalAlerts, PortalPay, TPipe, LangSwitch, NotificationBell, PortalSurvey, PortalSign, TableSearch, LxSelect, Pager, RowMenu, ReactiveFormsModule, DatePipe],
  template: `
    <section class="mx-auto max-w-7xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">{{ 'Welcome' | t }}{{ me() ? ', ' + me()!.fullName : '' }}</h1>
      <div class="mt-2 flex items-center gap-3"><lx-lang-switch class="block" /><lx-notification-bell (picked)="goTo($event.kind)" /></div>
      @if (me(); as m) { <p class="text-navy/70">{{ m.clientName }} - {{ 'client' | t }} {{ m.clientReference }}</p> }
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <lx-portal-survey />

      <div class="mt-5 flex flex-wrap gap-2" role="tablist" [attr.aria-label]="'Portal sections' | t">
        @for (t of tabs; track t[0]) {
          <button type="button" role="tab" [attr.aria-selected]="tab() === t[0]" [class]="tab() === t[0] ? 'lx-btn-primary' : 'lx-btn-ghost'" (click)="open(t[0])">{{ t[1] | t }}</button>
        }
      </div>

      <div class="mt-4" role="tabpanel">
        @switch (tab()) {
          @case ('home') {
            @if (home(); as h) {
              <div class="grid gap-3 sm:grid-cols-2 lg:grid-cols-3">
                <div class="lx-card sm:col-span-2 lg:col-span-3">
                  <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/70">{{ 'Your next appointment' | t }}</h2>
                  @if (h.nextAppointment; as a) {
                    <p class="mt-2 text-lg font-semibold text-navy">{{ a.topic }}</p>
                    <p class="text-sm">{{ a.startsAt | date: 'fullDate' }} at {{ a.startsAt | date: 'shortTime' }}, {{ a.durationMinutes }} {{ 'minutes' | t }}@if (a.location) { - {{ a.location }} }
                      @if (a.eventId) { <button type="button" class="ml-2 underline" (click)="addToCalendar(a.eventId)">{{ 'Add to calendar' | t }}</button> }</p>
                  } @else {
                    <p class="mt-2 text-sm text-navy/70">{{ 'No appointment is booked.' | t }}
                      <button type="button" class="font-medium text-navy underline" (click)="open('appointments')">{{ 'Ask for one' | t }}</button></p>
                  }
                </div>
                <button type="button" class="lx-card text-left" (click)="open('messages')">
                  <span class="text-3xl font-semibold text-navy">{{ h.unreadMessages }}</span>
                  <span class="block text-sm text-navy/70">{{ (h.unreadMessages === 1 ? 'new message from your law firm' : 'new messages from your law firm') | t }}</span></button>
                <button type="button" class="lx-card text-left" (click)="open('invoices')">
                  <span class="text-3xl font-semibold text-navy">{{ rwf(h.balanceDue) }}</span>
                  <span class="block text-sm text-navy/70">{{ (h.unpaidInvoices === 1 ? '{n} unpaid invoice' : '{n} unpaid invoices') | t: { n: h.unpaidInvoices } }}@if (h.overdueInvoices > 0) { <strong class="text-danger"> - {{ '{n} overdue' | t: { n: h.overdueInvoices } }}</strong> }</span></button>
                @if (h.waitingPayments) {
                  <button type="button" class="lx-card text-left" (click)="open('invoices')">
                    <span class="text-3xl font-semibold text-navy">{{ rwf(h.waitingPaymentAmount ?? 0) }}</span>
                    <span class="block text-sm text-navy/70">{{ 'waiting for the firm to confirm your payment' | t }}</span></button>
                }
                @if (h.paidTotal) {
                  <button type="button" class="lx-card text-left" (click)="open('invoices')">
                    <span class="text-3xl font-semibold text-navy">{{ rwf(h.paidTotal) }}</span>
                    <span class="block text-sm text-navy/70">{{ 'paid so far' | t }}</span>
                    @if (h.lastPayment; as p) { <span class="block text-sm text-navy/70">{{ 'Last payment' | t }}: {{ rwf(p.amount) }}, {{ p.paidOn | date: 'mediumDate' }} ({{ p.invoiceNumber }})</span> }</button>
                }
                <button type="button" class="lx-card text-left" (click)="open('documents')">
                  <span class="text-3xl font-semibold text-navy">{{ h.newDocuments }}</span>
                  <span class="block text-sm text-navy/70">{{ (h.newDocuments === 1 ? 'document shared with you in the last 2 weeks' : 'documents shared with you in the last 2 weeks') | t }}</span></button>
                <button type="button" class="lx-card text-left" (click)="open('matters')">
                  <span class="text-3xl font-semibold text-navy">{{ h.activeMatters }}</span>
                  <span class="block text-sm text-navy/70">{{ (h.activeMatters === 1 ? 'open matter' : 'open matters') | t }}</span></button>
                <button type="button" class="lx-card text-left" (click)="open('send')">
                  <span class="text-3xl font-semibold text-navy">{{ h.pendingUploads }}</span>
                  <span class="block text-sm text-navy/70">{{ (h.pendingUploads === 1 ? 'document you sent, waiting for review' : 'documents you sent, waiting for review') | t }}</span></button>
                <button type="button" class="lx-card text-left" (click)="open('appointments')">
                  <span class="text-3xl font-semibold text-navy">{{ h.pendingAppointments }}</span>
                  <span class="block text-sm text-navy/70">{{ (h.pendingAppointments === 1 ? 'appointment request waiting for the firm' : 'appointment requests waiting for the firm') | t }}</span></button>
              </div>
            } @else { <p class="lx-card text-center text-navy/70" role="status">{{ 'Loading...' | t }}</p> }
          }
          @case ('matters') {
            <ul class="space-y-3">
              @for (m of matters(); track m.id) {
                <li class="lx-card"><p class="font-medium text-navy">{{ m.title }}</p>
                  <p class="text-sm text-navy/70">{{ m.reference }} - {{ m.category }} - opened {{ m.openedOn | date: 'mediumDate' }}</p>
                  <p class="mt-2 text-sm"><span class="lx-badge-neutral">{{ pretty(m.status) }}</span>
                    @if (m.leadLawyer) { <span class="ml-2 text-navy/70">Your lawyer: {{ m.leadLawyer }}</span> }</p>
                  @if (m.nextStep) {
                    <p class="mt-2 rounded-lg bg-gold/10 p-2 text-sm" data-testid="next-step"><strong>{{ 'Next step' | t }}:</strong> {{ m.nextStep }}@if (m.nextStepOn) { <span class="text-navy/70"> ({{ m.nextStepOn | date: 'mediumDate' }})</span> }</p>
                  }
                  @if (m.nextHearing; as h) {
                    <p class="mt-2 text-sm" data-testid="next-hearing"><strong>{{ 'Next hearing' | t }}:</strong> {{ h.startsAt | date: 'fullDate' }} {{ h.startsAt | date: 'shortTime' }}@if (h.court) { - {{ h.court }} }
                      <button type="button" class="ml-2 underline" (click)="addToCalendar(h.id)">{{ 'Add to calendar' | t }}</button></p>
                  }
                  <button type="button" class="mt-2 text-sm font-medium text-navy underline" [attr.aria-expanded]="progressFor() === m.id" (click)="toggleProgress(m.id)">
                    {{ (progressFor() === m.id ? 'Hide progress' : 'See progress') | t }}</button>
                  @if (progressFor() === m.id) {
                    <ol class="mt-2 space-y-2 border-l-2 border-gold pl-3 text-sm" aria-label="Progress of this matter">
                      @for (p of progress(); track $index) {
                        <li><p class="font-medium">{{ p.title }}</p>@if (p.body) { <p class="whitespace-pre-line text-navy/80">{{ p.body }}</p> }
                          <p class="text-xs text-navy/70">{{ p.at | date: 'mediumDate' }}@if (p.kind === 'HEARING' && p.ref) { - <button type="button" class="underline" (click)="addToCalendar(p.ref)">{{ 'Add to calendar' | t }}</button> }</p></li>
                      } @empty { <li class="text-navy/70">{{ 'Nothing to show yet.' | t }}</li> }
                    </ol>
                  }</li>
              } @empty { <li class="lx-card text-center text-navy/70">{{ 'You have no matters yet.' | t }}</li> }
            </ul>
          }
          @case ('documents') {
            <lx-table-search [paging]="docPaging" />
            <div class="lx-card overflow-x-auto p-0"><table class="lx-table">
              <thead><tr><th class="px-4 py-3">{{ 'Document' | t }}</th><th class="px-4 py-3">{{ 'Matter' | t }}</th><th class="px-4 py-3">{{ 'Updated' | t }}</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr></thead>
              <tbody>@for (d of docPaging.rows(); track d.id) {
                <tr class="border-b border-navy/5 last:border-0"><td class="px-4 py-3 font-medium">{{ d.title }}<span class="block text-xs text-navy/70">{{ d.category }}</span></td>
                  <td class="px-4 py-3">{{ d.matterReference || '-' }}</td><td class="px-4 py-3">{{ d.updatedAt | date: 'mediumDate' }}</td>
                  <td class="lx-actions"><lx-row-menu [actions]="[{ id: 'download', label: 'Download', icon: 'download' }]" [label]="'Actions for ' + d.title" (selected)="download(d)" /></td></tr>
              } @empty { <tr><td colspan="4" class="px-4 py-10 text-center text-navy/70">{{ 'Your lawyer has not shared any documents yet.' | t }}</td></tr> }</tbody></table>
              <lx-pager [page]="docPaging.page()" [size]="docPaging.size()" [total]="docPaging.total()" (pageChange)="docPaging.goto($event)" (sizeChange)="docPaging.setSize($event)" /></div>
          }
          @case ('send') {
            @if (docRequests().length) {
              <div class="lx-card mb-4">
                <h2 class="text-lg font-semibold">{{ 'Documents your law firm asked you for' | t }}</h2>
                <ul class="mt-2 divide-y divide-navy/5 text-sm">
                  @for (r of docRequests(); track r.id) {
                    <li class="flex flex-wrap items-center justify-between gap-2 py-2">
                      <span><span class="font-medium">{{ r.title }}</span>
                        <span class="block text-xs text-navy/70">@if (r.description) { {{ r.description }} - }@if (r.dueDate) { {{ 'needed by' | t }} {{ r.dueDate | date: 'mediumDate' }} }@if (r.overdue) { <strong class="text-danger"> - {{ 'overdue' | t }}</strong> }</span></span>
                      @if (r.status === 'OPEN') {
                        <button type="button" [class]="requestId() === r.id ? 'lx-btn-primary' : 'lx-btn-ghost'" (click)="chooseRequest(r.id)">{{ (requestId() === r.id ? 'Selected' : 'Send this') | t }}</button>
                      } @else { <span class="lx-badge-warn">{{ 'Sent, waiting for review' | t }}</span> }
                    </li>
                  }
                </ul>
                @if (requestId()) { <p class="mt-2 text-sm text-navy/70">{{ 'Pick the file below and press Send: it will be sent for the document you selected.' | t }}</p> }
              </div>
            }
            <div class="lx-card">
              <h2 class="text-lg font-semibold">{{ 'Send a document to your law firm' | t }}</h2>
              <p class="mt-1 text-sm text-navy/70">{{ 'Your lawyer reviews it before it is added to your file. PDF, Word, Excel, PowerPoint, text and image files up to 25 MB.' | t }}</p>
              <form class="mt-3 space-y-3" [formGroup]="uploadForm" (ngSubmit)="sendFile()" novalidate>
                <div><label class="lx-label" for="up-f">{{ 'File' | t }}</label><input id="up-f" type="file" class="lx-input" (change)="pick($event)" /></div>
                <div><label class="lx-label" for="up-m">{{ 'Matter (optional)' | t }}</label>
                  <select id="up-m" class="lx-input" formControlName="matterId"><option value="">{{ 'Not for a particular matter' | t }}</option>
                    @for (m of matters(); track m.id) { <option [value]="m.id">{{ m.reference }} - {{ m.title }}</option> }</select></div>
                <div><label class="lx-label" for="up-n">{{ 'Note (optional)' | t }}</label><input id="up-n" class="lx-input" formControlName="note" maxlength="500" /></div>
                <button class="lx-btn-primary" type="submit" [disabled]="busy() || !file()">{{ 'Send' | t }}</button>
              </form>
            </div>
            <ul class="mt-4 space-y-2">
              @for (u of uploads(); track u.id) {
                <li class="lx-card flex flex-wrap items-center justify-between gap-2 text-sm"><span><span class="font-medium">{{ u.filename }}</span>
                    <span class="block text-xs text-navy/70">{{ 'Sent' | t }} {{ u.createdAt | date: 'medium' }}@if (u.reviewNote) { - {{ u.reviewNote }} }</span></span>
                  <span [class]="u.status === 'ACCEPTED' ? 'lx-badge-ok' : u.status === 'REJECTED' ? 'lx-badge-bad' : 'lx-badge-warn'">{{ (u.status === 'PENDING' ? 'Waiting for review' : pretty(u.status)) | t }}</span></li>
              } @empty { <li class="text-sm text-navy/70">{{ 'You have not sent any documents.' | t }}</li> }
            </ul>
          }
          @case ('appointments') {
            @if (slots().length) {
              <div class="lx-card mb-4">
                <h2 class="text-lg font-semibold">{{ 'Book a time that suits you' | t }}</h2>
                <p class="mt-1 text-sm text-navy/70">{{ 'Pick a time and it is booked straight away. Please do not put confidential details in the topic.' | t }}</p>
                <ul class="mt-3 grid gap-2 sm:grid-cols-2 lg:grid-cols-3">
                  @for (s of slots(); track s.id) {
                    <li><button type="button" [class]="slotChoice()?.id === s.id ? 'lx-btn-primary w-full' : 'lx-btn-ghost w-full'" (click)="chooseSlot(s)">
                      {{ s.startsAt | date: 'EEE d MMM, HH:mm' }}@if (s.location) { <span class="block text-xs font-normal">{{ s.location }}</span> }@if (s.with) { <span class="block text-xs font-normal">{{ 'with' | t }} {{ s.with }}</span> }</button></li>
                  }
                </ul>
                @if (slotChoice(); as c) {
                  <form class="mt-3 flex flex-wrap gap-2" [formGroup]="bookForm" (ngSubmit)="book()" novalidate>
                    <label class="sr-only" for="bk-t">{{ 'What is it about?' | t }}</label>
                    <input id="bk-t" class="lx-input flex-1" formControlName="topic" maxlength="200" [placeholder]="'What is it about?' | t" />
                    <button class="lx-btn-primary" type="submit" [disabled]="busy()">{{ 'Book' | t }} {{ c.startsAt | date: 'EEE d MMM, HH:mm' }}</button>
                  </form>
                }
              </div>
            }
            <div class="lx-card">
              <h2 class="text-lg font-semibold">{{ 'Ask for an appointment' | t }}</h2>
              <p class="mt-1 text-sm text-navy/70">{{ 'The firm will confirm a time or suggest another. Please do not put confidential details in the topic.' | t }}</p>
              <form class="mt-3 grid gap-3 sm:grid-cols-2" [formGroup]="apptForm" (ngSubmit)="requestAppointment()" novalidate>
                <div><label class="lx-label" for="ap-s">{{ 'Preferred date and time' | t }}</label><input id="ap-s" type="datetime-local" class="lx-input" formControlName="start" /></div>
                <div><label class="lx-label" for="ap-d">{{ 'Length' | t }}</label><select id="ap-d" class="lx-input" formControlName="durationMinutes">
                  <option value="30">{{ '30 minutes' | t }}</option><option value="45">{{ '45 minutes' | t }}</option><option value="60">{{ '1 hour' | t }}</option><option value="90">{{ '90 minutes' | t }}</option></select></div>
                <div class="sm:col-span-2"><label class="lx-label" for="ap-t">{{ 'Topic' | t }}</label><input id="ap-t" class="lx-input" formControlName="topic" maxlength="200" /></div>
                <div class="sm:col-span-2"><label class="lx-label" for="ap-m">{{ 'Matter (optional)' | t }}</label>
                  <select id="ap-m" class="lx-input" formControlName="matterId"><option value="">{{ 'Not for a particular matter' | t }}</option>
                    @for (m of matters(); track m.id) { <option [value]="m.id">{{ m.reference }} - {{ m.title }}</option> }</select></div>
                <div class="sm:col-span-2"><button class="lx-btn-primary" type="submit" [disabled]="busy()">{{ 'Send request' | t }}</button></div>
              </form>
            </div>
            <ul class="mt-4 space-y-2">
              @for (a of appointments(); track a.id) {
                <li class="lx-card flex flex-wrap items-center justify-between gap-2 text-sm"><span><span class="font-medium">{{ a.topic }}</span>
                    <span class="block text-xs text-navy/70">{{ a.preferredStart | date: 'medium' }}, {{ a.durationMinutes }} {{ 'minutes' | t }}@if (a.responseNote) { - {{ a.responseNote }} }</span></span>
                  <span class="flex items-center gap-2"><span [class]="a.status === 'CONFIRMED' ? 'lx-badge-ok' : a.status === 'DECLINED' ? 'lx-badge-bad' : 'lx-badge-warn'">{{ (a.status === 'PENDING' ? 'Waiting for the firm' : pretty(a.status)) | t }}</span>
                    @if (a.status === 'CONFIRMED' && isFuture(a.preferredStart)) { <button type="button" class="text-xs underline" (click)="cancelAppointment(a)">{{ 'Cancel' | t }}</button> }</span></li>
              } @empty { <li class="text-sm text-navy/70">{{ 'You have not asked for any appointments.' | t }}</li> }
            </ul>
          }
          @case ('invoices') {
            <div class="lx-card mb-3 flex flex-wrap items-end gap-3">
              <div><label class="lx-label" for="st-p">{{ 'Account statement' | t }}</label>
                <select id="st-p" class="lx-input" [value]="statementPeriod()" (change)="statementPeriod.set($any($event.target).value)">
                  <option value="12m">{{ 'Last 12 months' | t }}</option>
                  <option [value]="thisYear">{{ thisYear }}</option>
                  <option [value]="thisYear - 1">{{ thisYear - 1 }}</option></select></div>
              <button type="button" class="lx-btn-ghost" [disabled]="busy()" (click)="downloadStatement()">{{ 'Download statement (PDF)' | t }}</button>
            </div>
            <ul class="space-y-3">
              @for (i of invoices(); track i.id) {
                <li class="lx-card"><div class="flex flex-wrap items-center justify-between gap-2"><p class="font-medium text-navy">{{ i.invoiceNumber }} <span class="text-sm font-normal text-navy/70">{{ i.matterReference }}</span></p>
                    <span class="flex items-center gap-2"><span [class]="i.status === 'PAID' ? 'lx-badge-ok' : 'lx-badge-warn'">{{ pretty(i.status) | t }}</span>
                      <button type="button" class="text-sm font-medium text-navy underline" [attr.aria-label]="('Download PDF of invoice' | t) + ' ' + i.invoiceNumber" (click)="downloadInvoice(i)">PDF</button></span></div>
                  <ul class="mt-2 text-sm">@for (l of i.lines; track $index) { <li class="flex justify-between"><span>{{ l.description }}</span><span class="tabular-nums">{{ rwf(l.amount) }}</span></li> }</ul>
                  <dl class="mt-2 ml-auto grid w-64 grid-cols-2 gap-y-1 border-t border-navy/10 pt-2 text-sm">
                    @if (i.taxAmount) { <dt class="text-navy/70">{{ 'Tax' | t }}</dt><dd class="text-right tabular-nums">{{ rwf(i.taxAmount) }}</dd> }
                    <dt class="font-semibold">{{ 'Total' | t }}</dt><dd class="text-right font-semibold tabular-nums">{{ rwf(i.total) }}</dd>
                    @if (i.creditedAmount) { <dt class="text-navy/70">{{ 'Credit notes' | t }}</dt><dd class="text-right tabular-nums">- {{ rwf(i.creditedAmount) }}</dd> }
                    <dt class="text-navy/70">{{ 'Paid' | t }}</dt><dd class="text-right tabular-nums">{{ rwf(i.paidAmount) }}</dd>
                    @if (i.withheldAmount) { <dt class="text-navy/70">{{ 'Tax withheld' | t }}</dt><dd class="text-right tabular-nums">{{ rwf(i.withheldAmount) }}</dd> }
                    @if (i.refundedAmount) { <dt class="text-navy/70">{{ 'Refunded' | t }}</dt><dd class="text-right tabular-nums">- {{ rwf(i.refundedAmount) }}</dd> }
                    <dt class="font-semibold">{{ 'Balance' | t }}</dt><dd class="text-right font-semibold tabular-nums">{{ rwf(i.balance) }}</dd>
                  </dl>
                  @if (i.dueDate) { <p class="mt-1 text-right text-sm text-navy/70">{{ 'due' | t }} {{ i.dueDate | date: 'mediumDate' }}</p> }
                  @if (i.payments?.length) {
                    <div class="mt-2 text-sm"><p class="font-medium text-navy">{{ 'Payments received' | t }}</p>
                      <ul class="text-navy/80">@for (p of i.payments; track $index) { <li class="flex justify-between"><span>{{ p.paidOn | date: 'mediumDate' }} - {{ pretty(p.method) | t }}@if (p.id) { <button type="button" class="ml-2 text-xs underline" [attr.aria-label]="('Receipt' | t) + ' ' + (p.receiptNumber ?? '')" (click)="downloadReceipt(p)">{{ 'Receipt' | t }}</button> }</span><span class="tabular-nums">{{ rwf(p.amount) }}</span></li> }</ul></div>
                  }
                  <lx-portal-pay [invoiceId]="i.id" [invoiceNumber]="i.invoiceNumber" [balance]="i.balance" [payable]="i.balance > 0 && (i.status === 'ISSUED' || i.status === 'PARTIALLY_PAID')" [claim]="claimFor(i.id)" (changed)="loadClaims()" /></li>
              } @empty { <li class="lx-card text-center text-navy/70">{{ 'No invoices.' | t }}</li> }
            </ul>
            <p class="mt-3 text-xs text-navy/70">{{ 'To pay, use the details your law firm gave you and quote the invoice number.' | t }} {{ 'Then press "I have paid" on the invoice and attach your receipt.' | t }}</p>
          }
          @case ('funds') {
            <div class="lx-card">
              <p class="text-sm text-navy/70">{{ 'Money your law firm holds for you, for example an advance towards fees.' | t }}</p>
              <p class="mt-1 text-3xl font-semibold text-navy" role="status">{{ rwf(funds()?.balance ?? 0) }}</p>
              <p class="text-sm text-navy/70">{{ 'held for you today' | t }}</p>
            </div>
            <ul class="mt-3 space-y-2">
              @for (e of funds()?.entries ?? []; track $index) {
                <li class="lx-card flex flex-wrap items-center justify-between gap-2 text-sm">
                  <span><span class="font-medium">{{ fundsLabel(e.label) }}</span>
                    <span class="block text-xs text-navy/70">{{ e.date | date: 'mediumDate' }}@if (e.reference) { - {{ 'ref' | t }} {{ e.reference }} }</span></span>
                  <span class="text-right"><span [class]="e.amount < 0 ? 'font-semibold text-danger' : 'font-semibold text-success'">{{ e.amount < 0 ? '-' : '+' }}{{ rwf(e.amount < 0 ? -e.amount : e.amount) }}</span>
                    <span class="block text-xs text-navy/70">{{ 'balance' | t }} {{ rwf(e.balanceAfter) }}</span></span>
                </li>
              } @empty { <li class="lx-card text-center text-navy/70">{{ 'No money is held for you.' | t }}</li> }
            </ul>
            <p class="mt-3 text-xs text-navy/70">{{ 'If something here looks wrong, please contact your lawyer.' | t }}</p>
          }
          @case ('details') {
            <div class="lx-card max-w-xl">
              <h2 class="text-lg font-semibold">{{ 'Your contact details' | t }}</h2>
              <p class="mt-1 text-sm text-navy/70">{{ 'Tell us if your phone, email or address has changed. Your law firm checks the change before your record is updated.' | t }}</p>
              @if (contact()?.pending; as p) {
                <p class="mt-3 rounded-lg bg-gold/15 p-3 text-sm">{{ 'Sent' | t }} {{ p.createdAt | date: 'medium' }} - {{ 'waiting for your law firm to review.' | t }}
                  <button type="button" class="lx-btn-ghost ml-2" (click)="withdrawContact()">{{ 'Withdraw' | t }}</button></p>
              }
              <form class="mt-3 space-y-3" [formGroup]="contactForm" (ngSubmit)="sendContact()" novalidate>
                <div><label class="lx-label" for="cd-p">{{ 'Phone' | t }}</label><input id="cd-p" class="lx-input" formControlName="phone" inputmode="tel" maxlength="30" /></div>
                <div><label class="lx-label" for="cd-e">{{ 'Email' | t }}</label><input id="cd-e" class="lx-input" formControlName="email" type="email" maxlength="254" /></div>
                <div><label class="lx-label" for="cd-a">{{ 'Address' | t }}</label><input id="cd-a" class="lx-input" formControlName="address" maxlength="255" /></div>
                <div><label class="lx-label" for="cd-c">{{ 'City' | t }}</label><input id="cd-c" class="lx-input" formControlName="city" maxlength="100" /></div>
                <button class="lx-btn-primary" type="submit" [disabled]="busy() || !!contact()?.pending">{{ 'Send for review' | t }}</button>
              </form>
            </div>
            <lx-portal-alerts />
          }
          @case ('help') { <lx-portal-help /> }
          @case ('sign') { <lx-portal-sign /> }
          @case ('messages') {
            <div class="lx-card">
              <ul class="max-h-96 space-y-2 overflow-y-auto text-sm" aria-live="polite">
                @for (m of messages(); track m.id) {
                  <li [class]="m.senderKind === 'CLIENT' ? 'ml-8 rounded-lg bg-navy/5 p-3' : 'mr-8 rounded-lg bg-soft p-3'">
                    <span class="font-medium">{{ m.senderName }}</span> <span class="text-xs text-navy/70">{{ m.createdAt | date: 'medium' }} {{ m.matterReference }}</span>
                    <p class="mt-1 whitespace-pre-line">{{ m.body }}</p>
                    @for (f of m.attachments ?? []; track f.id) {
                      <button type="button" class="mt-1 block text-left text-xs text-slate underline" (click)="downloadAttachment(f)">{{ f.filename }} ({{ (f.sizeBytes / 1024).toFixed(0) }} KB)</button>
                    }
                    @if (m.senderKind === 'CLIENT' && m.readAt) { <p class="mt-1 text-xs text-navy/70" data-testid="seen">{{ 'Seen by your law firm' | t }} - {{ m.readAt | date: 'medium' }}</p> }</li>
                } @empty { <li class="text-navy/70">{{ 'No messages yet.' | t }}</li> }
              </ul>
              <form [formGroup]="msgForm" (ngSubmit)="send()" class="mt-3 flex gap-2" novalidate>
                <label class="sr-only" for="pm-b">{{ 'Message to your law firm' | t }}</label>
                <input id="pm-b" class="lx-input flex-1" formControlName="body" [placeholder]="'Write to your law firm' | t" />
                <button class="lx-btn-primary" type="submit" [disabled]="busy()">{{ 'Send' | t }}</button>
              </form>
              <div class="mt-2">
                <label class="lx-label" for="pm-f">{{ 'Attach files (optional, up to 5)' | t }}</label>
                <input id="pm-f" type="file" multiple class="lx-input" (change)="pickAttachments($event)" />
              </div>
              <p class="mt-2 text-xs text-navy/70">{{ 'For urgent matters, please phone your lawyer. Messages are not monitored around the clock.' | t }}</p>
            </div>
          }
        }
      </div>
    </section>
  `,
})
export class PortalPage {
  private readonly api = inject(ApiService);
  private readonly i18n = inject(I18n);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly rwf = rwf;
  protected readonly tabs: [Tab, string][] = [['home', 'Home'], ['matters', 'My matters'], ['documents', 'Documents'], ['send', 'Send a document'], ['appointments', 'Appointments'], ['invoices', 'Invoices'], ['funds', 'Money held for you'], ['sign', 'To accept'], ['messages', 'Messages'], ['help', 'Help'], ['details', 'My details']];
  protected readonly tab = signal<Tab>('home');
  protected readonly home = signal<PortalHome | null>(null);
  protected readonly me = signal<PortalMe | null>(null);
  protected readonly matters = signal<PortalMatter[]>([]);
  protected readonly documents = signal<PortalDocument[]>([]);
  protected readonly docPaging = new ClientPaging(() => this.documents());
  protected readonly invoices = signal<PortalInvoice[]>([]);
  protected readonly claims = signal<PaymentClaim[]>([]);
  protected readonly messages = signal<MessageItem[]>([]);
  protected readonly uploads = signal<UploadItem[]>([]);
  protected readonly funds = signal<{ balance: number; entries: { date: string; label: string; amount: number; balanceAfter: number; reference: string | null }[] } | null>(null);
  protected readonly slots = signal<{ id: string; startsAt: string; endsAt: string; location: string | null; with: string | null }[]>([]);
  protected readonly slotChoice = signal<{ id: string; startsAt: string } | null>(null);
  protected readonly bookForm = this.fb.group({ topic: ['', [Validators.required, Validators.maxLength(200)]] });
  protected readonly thisYear = new Date().getFullYear();
  protected readonly statementPeriod = signal<string>('12m');
  protected readonly docRequests = signal<{ id: string; title: string; description: string | null; dueDate: string | null; status: string; overdue: boolean }[]>([]);
  protected readonly requestId = signal<string | null>(null);
  protected readonly progressFor = signal<string | null>(null);
  protected readonly progress = signal<{ kind: string; title: string; body: string | null; at: string; ref?: string | null }[]>([]);
  protected readonly appointments = signal<AppointmentItem[]>([]);
  protected readonly contact = signal<ContactMine | null>(null);
  protected readonly contactForm = this.fb.group({ phone: [''], email: [''], address: [''], city: [''] });
  protected readonly file = signal<File | null>(null);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly msgForm = this.fb.group({ body: ['', [Validators.required, Validators.maxLength(4000)]] });

  protected readonly uploadForm = this.fb.group({ matterId: [''], note: [''] });
  protected readonly apptForm = this.fb.group({
    start: ['', Validators.required], durationMinutes: ['30'], topic: ['', [Validators.required, Validators.maxLength(200)]], matterId: [''],
  });

  constructor() {
    this.api.get<PortalMe>('/portal/me').subscribe({ next: (m) => this.me.set(m), error: (e) => this.error.set(errorMessage(e)) });
    this.open('home');
  }

  protected goTo(kind: string): void { this.open(tabForNotification(kind)); }

  protected open(t: Tab): void {
    this.tab.set(t);
    const fail = (e: unknown) => this.error.set(errorMessage(e));
    if (t === 'home') this.api.get<PortalHome>('/portal/home').subscribe({ next: (r) => this.home.set(r), error: fail });
    if (t === 'matters') this.api.get<PortalMatter[]>('/portal/matters').subscribe({ next: (r) => this.matters.set(r), error: fail });
    if (t === 'documents') this.api.get<PortalDocument[]>('/portal/documents').subscribe({ next: (r) => this.documents.set(r), error: fail });
    if (t === 'send' || t === 'appointments') this.api.get<PortalMatter[]>('/portal/matters').subscribe({ next: (r) => this.matters.set(r), error: fail });
    if (t === 'send') this.api.get<{ id: string; title: string; description: string | null; dueDate: string | null; status: string; overdue: boolean }[]>('/portal/document-requests').subscribe({ next: (r) => this.docRequests.set(r), error: fail });
    if (t === 'send') this.api.get<UploadItem[]>('/portal/uploads').subscribe({ next: (r) => this.uploads.set(r), error: fail });
    if (t === 'appointments') this.api.get<{ id: string; startsAt: string; endsAt: string; location: string | null; with: string | null }[]>('/portal/slots').subscribe({ next: (r) => this.slots.set(r), error: fail });
    if (t === 'appointments') this.api.get<AppointmentItem[]>('/portal/appointments').subscribe({ next: (r) => this.appointments.set(r), error: fail });
    if (t === 'invoices') this.api.get<PortalInvoice[]>('/portal/invoices').subscribe({ next: (r) => this.invoices.set(r), error: fail });
    if (t === 'invoices') this.loadClaims();
    if (t === 'funds') this.api.get<{ balance: number; entries: { date: string; label: string; amount: number; balanceAfter: number; reference: string | null }[] }>('/portal/funds').subscribe({ next: (r) => this.funds.set(r), error: fail });
    if (t === 'details') this.api.get<ContactMine>('/portal/contact').subscribe({
      next: (r) => { this.contact.set(r); this.contactForm.reset({ phone: r.current.phone ?? '', email: r.current.email ?? '', address: r.current.address ?? '', city: r.current.city ?? '' }); }, error: fail,
    });
    if (t === 'messages') this.api.get<MessageItem[]>('/portal/messages').subscribe({ next: (r) => this.messages.set(r), error: fail });
  }

  protected isFuture(iso: string): boolean { return new Date(iso).getTime() > Date.now(); }
  protected chooseSlot(s: { id: string; startsAt: string }): void { this.slotChoice.set(this.slotChoice()?.id === s.id ? null : s); }

  protected book(): void {
    const c = this.slotChoice();
    if (!c) return;
    if (this.bookForm.invalid) { this.error.set(this.i18n.t('Say what the appointment is about.')); return; }
    this.busy.set(true);
    this.error.set(null);
    this.api.post(`/portal/slots/${c.id}/book`, { topic: this.bookForm.getRawValue().topic.trim() }).subscribe({
      next: () => { this.busy.set(false); this.slotChoice.set(null); this.bookForm.reset({ topic: '' }); this.open('appointments'); },
      error: (e) => { this.busy.set(false); this.slotChoice.set(null); this.error.set(errorMessage(e)); this.open('appointments'); },
    });
  }

  protected cancelAppointment(a: AppointmentItem): void {
    this.api.post(`/portal/appointments/${a.id}/cancel`, {}).subscribe({ next: () => this.open('appointments'), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected loadClaims(): void {
    this.api.get<PaymentClaim[]>('/portal/payment-claims').subscribe({ next: (r) => this.claims.set(r), error: (e) => this.error.set(errorMessage(e)) });
  }

  /** The newest claim on an invoice, which is the one that matters to the client. */
  protected claimFor(invoiceId: string): PaymentClaim | null {
    return this.claims().find((c) => c.invoiceId === invoiceId) ?? null;
  }

  protected downloadReceipt(p: { id?: string; receiptNumber?: string }): void {
    if (!p.id) return;
    this.api.blob(`/portal/payments/${p.id}/receipt.pdf`).subscribe({ next: (r) => saveBlob(r.body as Blob, `${p.receiptNumber ?? 'receipt'}.pdf`), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected downloadInvoice(i: PortalInvoice): void {
    this.api.blob(`/portal/invoices/${i.id}/pdf`).subscribe({ next: (r) => saveBlob(r.body as Blob, `invoice-${i.invoiceNumber}.pdf`), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected downloadStatement(): void {
    const p = this.statementPeriod();
    const query = p === '12m' ? '' : `?from=${p}-01-01&to=${p}-12-31`;
    this.busy.set(true);
    this.api.blob(`/portal/statement.pdf${query}`).subscribe({
      next: (r) => { this.busy.set(false); saveBlob(r.body as Blob, p === '12m' ? 'account-statement.pdf' : `account-statement-${p}.pdf`); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  /** Saves a hearing or appointment as a calendar file the phone or computer can open. */
  protected addToCalendar(eventId: string): void {
    this.api.blob(`/portal/events/${eventId}/calendar.ics`).subscribe({ next: (r) => saveBlob(r.body as Blob, 'lexora-event.ics'), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected toggleProgress(id: string): void {
    if (this.progressFor() === id) { this.progressFor.set(null); return; }
    this.progress.set([]);
    this.progressFor.set(id);
    this.api.get<{ kind: string; title: string; body: string | null; at: string; ref?: string | null }[]>(`/portal/matters/${id}/progress`).subscribe({
      next: (r) => this.progress.set(r), error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected download(d: PortalDocument): void {
    this.api.blob(`/portal/documents/${d.id}/download`).subscribe({
      next: (r) => saveBlob(r.body as Blob, this.fileName(r.headers.get('Content-Disposition'), d.title)), error: (e) => this.error.set(errorMessage(e)),
    });
  }

  private fileName(header: string | null, fallback: string): string {
    const star = /filename\*=UTF-8''([^;]+)/i.exec(header ?? '');
    if (star) return decodeURIComponent(star[1]);
    return /filename="?([^";]+)"?/i.exec(header ?? '')?.[1] ?? fallback;
  }

  protected chooseRequest(id: string): void { this.requestId.set(this.requestId() === id ? null : id); }

  /** Money-held lines come from the server in English; "Paid towards invoice X" carries a number. */
  protected fundsLabel(label: string): string {
    const prefix = 'Paid towards invoice ';
    return label.startsWith(prefix) ? this.i18n.t('Paid towards invoice {n}', { n: label.slice(prefix.length) }) : this.i18n.t(label);
  }

  protected pick(e: Event): void { this.file.set((e.target as HTMLInputElement).files?.[0] ?? null); }

  protected sendFile(): void {
    const f = this.file();
    if (!f) return;
    const v = this.uploadForm.getRawValue();
    const form = new FormData();
    form.append('file', f);
    if (v.matterId) form.append('matterId', v.matterId);
    if (this.requestId()) form.append('requestId', this.requestId()!);
    if (v.note.trim()) form.append('note', v.note.trim());
    this.busy.set(true);
    this.error.set(null);
    this.api.upload<UploadItem>('/portal/uploads', form).subscribe({
      next: () => { this.busy.set(false); this.file.set(null); this.requestId.set(null); this.uploadForm.reset({ matterId: '', note: '' }); this.open('send'); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected requestAppointment(): void {
    if (this.apptForm.invalid) { this.apptForm.markAllAsTouched(); this.error.set(this.i18n.t('Choose a date and time and say what it is about.')); return; }
    const v = this.apptForm.getRawValue();
    this.busy.set(true);
    this.error.set(null);
    this.api.post<AppointmentItem>('/portal/appointments', {
      preferredStart: new Date(v.start).toISOString(), durationMinutes: Number(v.durationMinutes), topic: v.topic.trim(), matterId: v.matterId || null,
    }).subscribe({
      next: () => { this.busy.set(false); this.apptForm.reset({ start: '', durationMinutes: '30', topic: '', matterId: '' }); this.open('appointments'); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected pickAttachments(e: Event): void { this.attachFiles = Array.from((e.target as HTMLInputElement).files ?? []).slice(0, 5); }

  protected downloadAttachment(f: MessageAttachment): void {
    this.api.blob(`/portal/messages/attachments/${f.id}`).subscribe({ next: (r) => saveBlob(r.body as Blob, f.filename), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected sendContact(): void {
    this.busy.set(true);
    this.error.set(null);
    this.api.post('/portal/contact', this.contactForm.getRawValue()).subscribe({
      next: () => { this.busy.set(false); this.open('details'); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected withdrawContact(): void {
    this.api.post('/portal/contact/withdraw', {}).subscribe({ next: () => this.open('details'), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected send(): void {
    if (this.msgForm.invalid) return;
    this.busy.set(true);
    this.error.set(null);
    const files = this.attachFiles;
    const done = () => { this.busy.set(false); this.attachFiles = []; this.msgForm.reset(); this.open('messages'); };
    this.api.post<{ id: string }>('/portal/messages', this.msgForm.getRawValue()).subscribe({
      next: (m) => {
        if (!files.length) { done(); return; }
        forkJoin(files.map((f) => { const form = new FormData(); form.append('file', f); return this.api.upload(`/portal/messages/${m.id}/attachments`, form); })).subscribe({
          next: done,
          error: (e) => { this.busy.set(false); this.error.set('Your message was sent, but a file could not be attached: ' + errorMessage(e)); this.open('messages'); },
        });
      },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  private attachFiles: File[] = [];
}

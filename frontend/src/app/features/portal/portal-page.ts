import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { MessageItem, PortalDocument, PortalInvoice, PortalMatter, PortalMe, pretty, rwf } from '../../core/legal-models';

type Tab = 'matters' | 'documents' | 'invoices' | 'messages';

/** The client's own view: their matters (status only), documents the firm shared, issued invoices and messages. */
@Component({
  selector: 'lx-portal',
  imports: [ReactiveFormsModule, DatePipe],
  template: `
    <section class="mx-auto max-w-4xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">Welcome{{ me() ? ', ' + me()!.fullName : '' }}</h1>
      @if (me(); as m) { <p class="text-navy/60">{{ m.clientName }} - client {{ m.clientReference }}</p> }
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <div class="mt-5 flex flex-wrap gap-2" role="tablist" aria-label="Portal sections">
        @for (t of tabs; track t[0]) {
          <button type="button" role="tab" [attr.aria-selected]="tab() === t[0]" [class]="tab() === t[0] ? 'lx-btn-primary' : 'lx-btn-ghost'" (click)="open(t[0])">{{ t[1] }}</button>
        }
      </div>

      <div class="mt-4" role="tabpanel">
        @switch (tab()) {
          @case ('matters') {
            <ul class="space-y-3">
              @for (m of matters(); track m.id) {
                <li class="lx-card"><p class="font-medium text-navy">{{ m.title }}</p>
                  <p class="text-sm text-navy/60">{{ m.reference }} - {{ m.category }} - opened {{ m.openedOn | date: 'mediumDate' }}</p>
                  <p class="mt-2 text-sm"><span class="lx-badge-neutral">{{ pretty(m.status) }}</span>
                    @if (m.leadLawyer) { <span class="ml-2 text-navy/70">Your lawyer: {{ m.leadLawyer }}</span> }</p></li>
              } @empty { <li class="lx-card text-center text-navy/60">You have no matters yet.</li> }
            </ul>
          }
          @case ('documents') {
            <div class="lx-card overflow-x-auto p-0"><table class="w-full text-left text-sm">
              <thead class="border-b border-navy/10 bg-soft text-xs uppercase tracking-wide text-navy/60"><tr><th class="px-4 py-3">Document</th><th class="px-4 py-3">Matter</th><th class="px-4 py-3">Updated</th><th class="px-4 py-3"></th></tr></thead>
              <tbody>@for (d of documents(); track d.id) {
                <tr class="border-b border-navy/5 last:border-0"><td class="px-4 py-3 font-medium">{{ d.title }}<span class="block text-xs text-navy/60">{{ d.category }}</span></td>
                  <td class="px-4 py-3">{{ d.matterReference || '-' }}</td><td class="px-4 py-3">{{ d.updatedAt | date: 'mediumDate' }}</td>
                  <td class="px-4 py-3 text-right"><button class="lx-btn-ghost" type="button" (click)="download(d)">Download</button></td></tr>
              } @empty { <tr><td colspan="4" class="px-4 py-10 text-center text-navy/60">Your lawyer has not shared any documents yet.</td></tr> }</tbody></table></div>
          }
          @case ('invoices') {
            <ul class="space-y-3">
              @for (i of invoices(); track i.id) {
                <li class="lx-card"><div class="flex flex-wrap items-center justify-between gap-2"><p class="font-medium text-navy">{{ i.invoiceNumber }} <span class="text-sm font-normal text-navy/60">{{ i.matterReference }}</span></p>
                    <span [class]="i.status === 'PAID' ? 'lx-badge-ok' : 'lx-badge-warn'">{{ pretty(i.status) }}</span></div>
                  <ul class="mt-2 text-sm">@for (l of i.lines; track $index) { <li class="flex justify-between"><span>{{ l.description }}</span><span class="tabular-nums">{{ rwf(l.amount) }}</span></li> }</ul>
                  <p class="mt-2 flex justify-between border-t border-navy/10 pt-2 text-sm font-semibold"><span>Total {{ rwf(i.total) }}</span><span>Balance {{ rwf(i.balance) }}{{ i.dueDate ? ', due ' + (i.dueDate | date: 'mediumDate') : '' }}</span></p></li>
              } @empty { <li class="lx-card text-center text-navy/60">No invoices.</li> }
            </ul>
            <p class="mt-3 text-xs text-navy/60">To pay, use the details your law firm gave you and quote the invoice number.</p>
          }
          @case ('messages') {
            <div class="lx-card">
              <ul class="max-h-96 space-y-2 overflow-y-auto text-sm" aria-live="polite">
                @for (m of messages(); track m.id) {
                  <li [class]="m.senderKind === 'CLIENT' ? 'ml-8 rounded-lg bg-navy/5 p-3' : 'mr-8 rounded-lg bg-soft p-3'">
                    <span class="font-medium">{{ m.senderName }}</span> <span class="text-xs text-navy/50">{{ m.createdAt | date: 'medium' }} {{ m.matterReference }}</span>
                    <p class="mt-1 whitespace-pre-line">{{ m.body }}</p></li>
                } @empty { <li class="text-navy/60">No messages yet.</li> }
              </ul>
              <form [formGroup]="msgForm" (ngSubmit)="send()" class="mt-3 flex gap-2" novalidate>
                <label class="sr-only" for="pm-b">Message to your law firm</label>
                <input id="pm-b" class="lx-input flex-1" formControlName="body" placeholder="Write to your law firm" />
                <button class="lx-btn-primary" type="submit" [disabled]="busy()">Send</button>
              </form>
              <p class="mt-2 text-xs text-navy/60">For urgent matters, please phone your lawyer. Messages are not monitored around the clock.</p>
            </div>
          }
        }
      </div>
    </section>
  `,
})
export class PortalPage {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly rwf = rwf;
  protected readonly tabs: [Tab, string][] = [['matters', 'My matters'], ['documents', 'Documents'], ['invoices', 'Invoices'], ['messages', 'Messages']];
  protected readonly tab = signal<Tab>('matters');
  protected readonly me = signal<PortalMe | null>(null);
  protected readonly matters = signal<PortalMatter[]>([]);
  protected readonly documents = signal<PortalDocument[]>([]);
  protected readonly invoices = signal<PortalInvoice[]>([]);
  protected readonly messages = signal<MessageItem[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly msgForm = this.fb.group({ body: ['', [Validators.required, Validators.maxLength(4000)]] });

  constructor() {
    this.api.get<PortalMe>('/portal/me').subscribe({ next: (m) => this.me.set(m), error: (e) => this.error.set(errorMessage(e)) });
    this.open('matters');
  }

  protected open(t: Tab): void {
    this.tab.set(t);
    const fail = (e: unknown) => this.error.set(errorMessage(e));
    if (t === 'matters') this.api.get<PortalMatter[]>('/portal/matters').subscribe({ next: (r) => this.matters.set(r), error: fail });
    if (t === 'documents') this.api.get<PortalDocument[]>('/portal/documents').subscribe({ next: (r) => this.documents.set(r), error: fail });
    if (t === 'invoices') this.api.get<PortalInvoice[]>('/portal/invoices').subscribe({ next: (r) => this.invoices.set(r), error: fail });
    if (t === 'messages') this.api.get<MessageItem[]>('/portal/messages').subscribe({ next: (r) => this.messages.set(r), error: fail });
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

  protected send(): void {
    if (this.msgForm.invalid) return;
    this.busy.set(true);
    this.api.post('/portal/messages', this.msgForm.getRawValue()).subscribe({
      next: () => { this.busy.set(false); this.msgForm.reset(); this.open('messages'); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

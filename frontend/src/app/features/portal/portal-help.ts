import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';
import { TPipe } from '../../core/i18n/i18n';

interface Card { phone: string | null; email: string | null; address: string | null; hours: string | null; urgentNote: string | null }
interface Lawyer { name: string; email: string; matterReference: string }
interface Help { card: Card; lawyers: Lawyer[] }

export const FAQ: [string, string][] = [
  ['How do I see how my case is going?', 'Open "My matters" and choose "See progress". Your lawyer posts short updates there.'],
  ['How do I send a document to my lawyer?', 'Open "Send a document", choose the file and press Send. Your lawyer reviews it before it is added to your file. Files up to 25 MB: PDF, Word, Excel, PowerPoint, text and images.'],
  ['How do I pay an invoice?', 'Open "Invoices" and download the PDF. Pay with the details your law firm gave you and quote the invoice number. We record your payment when we receive it.'],
  ['How do I book a meeting?', 'Open "Appointments". Choose one of the open times, or ask for a time that suits you and your lawyer will confirm.'],
  ['My phone number or email has changed.', 'Open "My details", type the new details and send them. Your law firm checks the change before your record is updated.'],
  ['Is my information safe here?', 'Only you and the lawyers on your matters can see your files. Every file is checked for viruses. Please never share your password.'],
];

/** Help page: the firm's contact card, the client's own lawyers and the most common questions. */
@Component({
  selector: 'lx-portal-help',
  imports: [TPipe],
  template: `
    @if (error()) { <p class="mb-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
    <div class="grid gap-4 lg:grid-cols-2">
      <section class="lx-card" aria-labelledby="hp-c">
        <h2 id="hp-c" class="text-lg font-semibold">{{ 'Contact your law firm' | t }}</h2>
        @if (help(); as h) {
          <dl class="mt-3 space-y-2 text-sm">
            @if (h.card.phone) { <div><dt class="text-navy/70">{{ 'Phone' | t }}</dt><dd><a class="text-slate underline" [href]="'tel:' + h.card.phone">{{ h.card.phone }}</a></dd></div> }
            @if (h.card.email) { <div><dt class="text-navy/70">{{ 'Email' | t }}</dt><dd><a class="text-slate underline" [href]="'mailto:' + h.card.email">{{ h.card.email }}</a></dd></div> }
            @if (h.card.address) { <div><dt class="text-navy/70">{{ 'Visit us' | t }}</dt><dd>{{ h.card.address }}</dd></div> }
            @if (h.card.hours) { <div><dt class="text-navy/70">{{ 'Opening hours' | t }}</dt><dd>{{ h.card.hours }}</dd></div> }
            @if (!h.card.phone && !h.card.email && !h.card.address) { <p class="text-navy/70">{{ 'Your law firm has not added its contact details yet. Please use the Messages tab.' | t }}</p> }
          </dl>
          @if (h.card.urgentNote) { <p class="mt-3 rounded-lg bg-gold/15 p-3 text-sm">{{ h.card.urgentNote }}</p> }
          @if (h.lawyers.length) {
            <h3 class="mt-4 text-sm font-semibold uppercase tracking-wide text-navy/70">{{ 'Your lawyers' | t }}</h3>
            <ul class="mt-2 space-y-1 text-sm">
              @for (l of h.lawyers; track l.matterReference) {
                <li>{{ l.name }} <span class="text-navy/70">({{ l.matterReference }})</span> - <a class="text-slate underline" [href]="'mailto:' + l.email">{{ l.email }}</a></li>
              }
            </ul>
          }
        }
      </section>
      <section class="lx-card" aria-labelledby="hp-f">
        <h2 id="hp-f" class="text-lg font-semibold">{{ 'Common questions' | t }}</h2>
        <div class="mt-3 divide-y divide-navy/10">
          @for (q of faq; track q[0]) {
            <details class="py-2"><summary class="cursor-pointer text-sm font-medium text-navy">{{ q[0] | t }}</summary><p class="mt-1 text-sm text-navy/80">{{ q[1] | t }}</p></details>
          }
        </div>
      </section>
    </div>
  `,
})
export class PortalHelp {
  private readonly api = inject(ApiService);
  protected readonly faq = FAQ;
  protected readonly help = signal<Help | null>(null);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.api.get<Help>('/portal/help').subscribe({ next: (h) => this.help.set(h), error: (e) => this.error.set(errorMessage(e)) });
  }
}

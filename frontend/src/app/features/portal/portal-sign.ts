import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { I18n, TPipe } from '../../core/i18n/i18n';

export interface SignItem {
  id: string; documentTitle: string; versionNo: number; message: string | null; status: 'PENDING' | 'SIGNED' | 'DECLINED';
  requestedBy: string | null; createdAt: string; signedName: string | null; signedAt: string | null; declineReason: string | null;
}

/** Documents the firm asked the client to accept online. Read it, type your name, confirm. */
@Component({
  selector: 'lx-portal-sign',
  imports: [DatePipe, TPipe],
  template: `
    @if (error()) { <p class="mb-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
    <p class="mb-3 text-xs text-navy/70">{{ 'Accepting here is a simple online acceptance: we keep your name, the time and the exact version you accepted. It is not a qualified electronic signature. If you are unsure, ask your lawyer first.' | t }}</p>
    <ul class="space-y-3">
      @for (s of items(); track s.id) {
        <li class="lx-card">
          <div class="flex flex-wrap items-start justify-between gap-2">
            <div><p class="font-medium text-navy">{{ s.documentTitle }}</p>
              <p class="text-xs text-navy/70">{{ 'Sent' | t }} {{ s.createdAt | date: 'mediumDate' }}@if (s.requestedBy) { {{ 'by' | t }} {{ s.requestedBy }} }</p>
              @if (s.message) { <p class="mt-1 text-sm">{{ s.message }}</p> }</div>
            @if (s.status === 'SIGNED') { <span class="lx-badge-ok">{{ 'Accepted' | t }} {{ s.signedAt | date: 'mediumDate' }}</span> }
            @else if (s.status === 'DECLINED') { <span class="lx-badge-neutral">{{ 'Declined' | t }}</span> }
            @else { <span class="lx-badge-warn">{{ 'Waiting for you' | t }}</span> }
          </div>
          @if (s.status === 'PENDING') {
            <button type="button" class="mt-2 text-sm text-slate underline" (click)="open(s)">{{ 'Read the document first' | t }}</button>
            @if (declining() === s.id) {
              <div class="mt-3 flex flex-wrap gap-2">
                <label class="sr-only" [for]="'sg-r-' + s.id">{{ 'Why are you declining?' | t }}</label>
                <input [id]="'sg-r-' + s.id" #reason class="lx-input flex-1" maxlength="500" [placeholder]="'Why are you declining?' | t" />
                <button type="button" class="lx-btn-ghost" (click)="declining.set(null)">{{ 'Cancel' | t }}</button>
                <button type="button" class="lx-btn-primary" [disabled]="busy()" (click)="decline(s, reason.value)">{{ 'Decline' | t }}</button>
              </div>
            } @else {
              <div class="mt-3 space-y-2">
                <div><label class="lx-label" [for]="'sg-n-' + s.id">{{ 'Type your full name' | t }}</label>
                  <input [id]="'sg-n-' + s.id" #typed class="lx-input" maxlength="150" autocomplete="name" /></div>
                <label class="flex items-start gap-2 text-sm"><input #ok type="checkbox" class="mt-1" /> {{ 'I have read this document and I accept it.' | t }}</label>
                <div class="flex gap-2"><button type="button" class="lx-btn-ghost" (click)="declining.set(s.id)">{{ 'Decline' | t }}</button>
                  <button type="button" class="lx-btn-primary" [disabled]="busy()" (click)="sign(s, typed.value, ok.checked)">{{ 'Accept' | t }}</button></div>
              </div>
            }
          } @else if (s.status === 'SIGNED') {
            <p class="mt-2 text-sm text-navy/70">{{ 'Accepted as {name} on {date}.' | t: { name: s.signedName ?? '', date: (s.signedAt | date: 'medium') ?? '' } }}</p>
          } @else if (s.declineReason) {
            <p class="mt-2 text-sm text-navy/70">{{ 'Your reason:' | t }} {{ s.declineReason }}</p>
          }
        </li>
      } @empty { <li class="lx-card text-center text-navy/70">{{ 'Nothing is waiting for you to accept.' | t }}</li> }
    </ul>
  `,
})
export class PortalSign {
  private readonly api = inject(ApiService);
  private readonly i18n = inject(I18n);
  protected readonly items = signal<SignItem[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly declining = signal<string | null>(null);

  constructor() { this.load(); }

  private load(): void {
    this.api.get<SignItem[]>('/portal/signature-requests').subscribe({ next: (r) => this.items.set(r), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected open(s: SignItem): void {
    this.api.blob(`/portal/signature-requests/${s.id}/document`).subscribe({
      next: (r) => saveBlob(r.body as Blob, s.documentTitle), error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected sign(s: SignItem, name: string, confirmed: boolean): void {
    if (name.trim().length < 3) { this.error.set(this.i18n.t('Type your full name to accept.')); return; }
    if (!confirmed) { this.error.set(this.i18n.t('Tick the box to confirm you have read the document.')); return; }
    this.answer(`/portal/signature-requests/${s.id}/sign`, { typedName: name.trim(), confirm: true });
  }

  protected decline(s: SignItem, reason: string): void {
    if (!reason.trim()) { this.error.set(this.i18n.t('Please say why you are declining.')); return; }
    this.answer(`/portal/signature-requests/${s.id}/decline`, { reason: reason.trim() });
  }

  private answer(path: string, body: object): void {
    this.busy.set(true);
    this.error.set(null);
    this.api.post(path, body).subscribe({
      next: () => { this.busy.set(false); this.declining.set(null); this.load(); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { RetentionDisposal, RetentionItem, RetentionSummary } from '../../core/legal-models';
import { ClientPaging } from '../../core/ui/client-paging';
import { TableSearch } from '../../core/ui/table-search';
import { Modal } from '../../core/ui/modal';
import { Pager } from '../../core/ui/pager';
import { RowAction, RowMenu } from '../../core/ui/row-menu';

type Scope = 'due' | 'soon' | 'hold' | 'disposed';
type Mode = 'extend' | 'hold' | 'release' | 'dispose';
const TITLE: Record<Mode, string> = { extend: 'Extend retention', hold: 'Place a legal hold', release: 'Release the legal hold', dispose: 'Request disposal' };

/**
 * Documents past their retention date. Nothing is deleted automatically: a reviewer extends the date, places a legal
 * hold, or requests disposal, which waits for a second person's approval under Approvals.
 */
@Component({
  selector: 'lx-retention',
  imports: [TableSearch, Pager, RowMenu, ReactiveFormsModule, DatePipe, Modal],
  template: `
    <section class="mx-auto max-w-7xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">Retention review</h1>
      <p class="text-navy/70">Documents whose retention period has ended. Nothing is deleted automatically; you decide what happens to each one.</p>
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      @if (summary(); as s) {
        <div class="mt-5 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/70">Past retention</p><p class="mt-2 font-serif text-3xl font-semibold" [class.text-danger]="s.pastRetention > 0">{{ s.pastRetention }}</p></div>
          <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/70">Due in 90 days</p><p class="mt-2 font-serif text-3xl font-semibold text-navy">{{ s.comingUp }}</p></div>
          <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/70">Under legal hold</p><p class="mt-2 font-serif text-3xl font-semibold text-navy">{{ s.onHold }}</p></div>
          <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/70">Disposed of</p><p class="mt-2 font-serif text-3xl font-semibold text-navy">{{ s.disposed }}</p></div>
        </div>
      }

      <div class="mt-6 mb-4 flex flex-wrap gap-x-1 border-b-2 border-navy/10" role="tablist" aria-label="Retention lists">
        @for (t of tabs; track t.id) {
          <button type="button" role="tab" [attr.aria-selected]="scope() === t.id" [attr.tabindex]="scope() === t.id ? 0 : -1"
                  class="-mb-0.5 border-b-4 px-4 py-2.5 text-sm font-bold transition"
                  [class]="scope() === t.id ? 'border-gold text-navy' : 'border-transparent text-navy/70 hover:border-navy/20 hover:text-navy'" (click)="show(t.id)">{{ t.label }}</button>
        }
      </div>

      @if (scope() !== 'disposed') {
        <lx-table-search [paging]="paging" />
        <div class="lx-card overflow-x-auto p-0">
          <table class="lx-table">
            <thead><tr><th class="px-4 py-3">Document</th><th class="px-4 py-3">Retention</th><th class="px-4 py-3">Status</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr></thead>
            <tbody>
              @for (d of paging.rows(); track d.id) {
                <tr class="border-t border-navy/10">
                  <td class="px-4 py-3"><span class="font-medium">{{ d.title }}</span>
                    <span class="block text-xs text-navy/70">{{ d.clientName }}{{ d.matterReference ? ' - ' + d.matterReference : '' }}{{ d.category ? ' - ' + d.category : '' }} - {{ d.versions }} version(s)</span></td>
                  <td class="px-4 py-3">{{ d.retentionUntil | date: 'mediumDate' }}<span class="block text-xs text-navy/70">{{ d.policy }}</span></td>
                  <td class="px-4 py-3">
                    @if (d.legalHold) { <span class="lx-badge-bad">Legal hold</span><span class="block text-xs text-navy/70">{{ d.legalHoldReason }}</span> }
                    @else if (d.disposalPending) { <span class="lx-badge-warn">Disposal awaiting approval</span> }
                    @else if (d.daysOverdue > 0) { <span class="lx-badge-warn">{{ d.daysOverdue }} day(s) past</span> }
                    @else { <span class="lx-badge-neutral">Not yet due</span> }
                  </td>
                  <td class="lx-actions"><lx-row-menu [actions]="actions(d)" [label]="'Actions for ' + d.title" (selected)="act(d, $event)" /></td>
                </tr>
              } @empty { <tr><td colspan="4" class="px-4 py-10 text-center text-navy/70">Nothing to review here.</td></tr> }
            </tbody>
          </table>
          <lx-pager [hideWhenFits]="true" [page]="paging.page()" [size]="paging.size()" [total]="paging.total()" (pageChange)="paging.goto($event)" (sizeChange)="paging.setSize($event)" />
        </div>
      } @else {
        <lx-table-search [paging]="disposalPaging" />
        <div class="lx-card overflow-x-auto p-0">
          <table class="lx-table">
            <thead><tr><th class="px-4 py-3">Document</th><th class="px-4 py-3">Why</th><th class="px-4 py-3">Asked / approved by</th><th class="px-4 py-3">Disposed</th></tr></thead>
            <tbody>
              @for (x of disposalPaging.rows(); track x.id) {
                <tr class="border-t border-navy/10">
                  <td class="px-4 py-3"><span class="font-medium">{{ x.title }}</span><span class="block text-xs text-navy/70">{{ x.clientName }}{{ x.matterReference ? ' - ' + x.matterReference : '' }} - {{ x.versions }} version(s)</span></td>
                  <td class="lx-wrap px-4 py-3">{{ x.reason }}<span class="block text-xs text-navy/70">Retention ended {{ x.retentionUntil | date: 'mediumDate' }}</span></td>
                  <td class="px-4 py-3">{{ x.requestedBy }}<span class="block text-xs text-navy/70">{{ x.approvedBy ? 'approved by ' + x.approvedBy : '' }}</span></td>
                  <td class="px-4 py-3">{{ x.disposedAt | date: 'medium' }}</td>
                </tr>
              } @empty { <tr><td colspan="4" class="px-4 py-10 text-center text-navy/70">No documents have been disposed of.</td></tr> }
            </tbody>
          </table>
          <lx-pager [hideWhenFits]="true" [page]="disposalPaging.page()" [size]="disposalPaging.size()" [total]="disposalPaging.total()" (pageChange)="disposalPaging.goto($event)" (sizeChange)="disposalPaging.setSize($event)" />
        </div>
      }
    </section>

    @if (mode(); as m) {
      @if (target(); as d) {
        <lx-modal [heading]="title(m)" (closed)="close()">
          <form [formGroup]="form" (ngSubmit)="submit(m, d)" class="space-y-3" novalidate>
            <p class="text-sm"><strong>{{ d.title }}</strong></p>
            @if (m === 'extend') {
              <div><label class="lx-label" for="rt-d">Keep until</label><input id="rt-d" type="date" class="lx-input" [min]="tomorrow()" formControlName="newDate" /></div>
            }
            @if (m === 'dispose') {
              <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="note">Disposal is permanent: the document, every version and the stored files are removed. Only a record that it existed (title, dates, file fingerprints, who agreed and why) is kept. Nothing happens until someone else approves it.</p>
            }
            @if (m === 'hold') { <p class="text-sm text-navy/70">While a document is on legal hold it cannot be disposed of and its retention cannot be changed.</p> }
            <div><label class="lx-label" for="rt-r">Reason</label><input id="rt-r" class="lx-input" maxlength="500" formControlName="reason" /></div>
            @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
            <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="close()">Cancel</button>
              <button class="lx-btn-primary" type="submit" [disabled]="busy()">{{ m === 'dispose' ? 'Send for approval' : 'Save' }}</button></div>
          </form>
        </lx-modal>
      }
    }
  `,
})
export class RetentionPage {
  private readonly api = inject(ApiService);
  protected readonly tabs: { id: Scope; label: string }[] = [
    { id: 'due', label: 'Past retention' }, { id: 'soon', label: 'Coming up' }, { id: 'hold', label: 'Legal hold' }, { id: 'disposed', label: 'Disposed' },
  ];
  protected readonly scope = signal<Scope>('due');
  protected readonly items = signal<RetentionItem[]>([]);
  protected readonly disposals = signal<RetentionDisposal[]>([]);
  protected readonly summary = signal<RetentionSummary | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly paging = new ClientPaging(() => this.items());
  protected readonly disposalPaging = new ClientPaging(() => this.disposals());
  protected readonly count = computed(() => this.items().length);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly mode = signal<Mode | null>(null);
  protected readonly target = signal<RetentionItem | null>(null);
  protected readonly busy = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly form = this.fb.group({ newDate: [''], reason: ['', Validators.required] });
  protected readonly tomorrow = () => new Date(Date.now() + 86_400_000).toISOString().slice(0, 10);

  constructor() { this.load(); }

  protected show(s: Scope): void { this.scope.set(s); this.load(); }

  protected actions(d: RetentionItem): RowAction[] {
    if (d.legalHold) return [{ id: 'release', label: 'Release legal hold', icon: 'lock' }];
    const a: RowAction[] = [{ id: 'extend', label: 'Extend retention', icon: 'calendar' }, { id: 'hold', label: 'Place legal hold', icon: 'shield' }];
    if (d.daysOverdue > 0 && !d.disposalPending) a.push({ id: 'dispose', label: 'Request disposal', icon: 'trash', danger: true });
    return a;
  }

  protected load(): void {
    this.api.get<RetentionSummary>('/retention/summary').subscribe({ next: (s) => this.summary.set(s), error: (e) => this.error.set(errorMessage(e)) });
    if (this.scope() === 'disposed') {
      this.api.get<RetentionDisposal[]>('/retention/disposals').subscribe({ next: (r) => this.disposals.set(r), error: (e) => this.error.set(errorMessage(e)) });
    } else {
      this.api.get<RetentionItem[]>(`/retention/documents?scope=${this.scope()}`).subscribe({ next: (r) => { this.items.set(r); this.error.set(null); }, error: (e) => this.error.set(errorMessage(e)) });
    }
  }

  protected title(m: Mode): string { return TITLE[m]; }

  protected act(d: RetentionItem, id: string): void {
    this.formError.set(null);
    this.form.reset({ newDate: '', reason: '' });
    this.target.set(d);
    this.mode.set(id as Mode);
  }

  protected close(): void { this.mode.set(null); this.target.set(null); }

  protected submit(m: Mode, d: RetentionItem): void {
    const v = this.form.getRawValue();
    if (!v.reason.trim()) { this.formError.set('Give a reason.'); return; }
    if (m === 'extend' && !v.newDate) { this.formError.set('Choose the new date.'); return; }
    const body = m === 'extend' ? { newDate: v.newDate, reason: v.reason.trim() } : { reason: v.reason.trim() };
    const path = { extend: 'extend', hold: 'hold', release: 'release-hold', dispose: 'dispose' }[m];
    this.busy.set(true);
    this.formError.set(null);
    this.api.post<{ approval?: unknown }>(`/retention/documents/${d.id}/${path}`, body).subscribe({
      next: (r) => {
        this.busy.set(false);
        this.close();
        this.notice.set(m === 'dispose' && r.approval ? 'Sent for approval. Nothing is removed until someone else approves it; follow it under Approvals.'
          : { extend: 'Retention extended.', hold: 'Legal hold placed.', release: 'Legal hold released.', dispose: 'Document disposed of.' }[m]);
        this.load();
      },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }
}

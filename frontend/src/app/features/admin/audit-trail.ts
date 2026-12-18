import { Component, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { Pager } from '../../core/ui/pager';

interface AuditEntry {
  id: number;
  occurredAt: string;
  actorEmail: string | null;
  action: string;
  entityType: string | null;
  entityId: string | null;
  outcome: string;
  ipAddress: string | null;
  details: string | null;
}
interface AuditPage { items: AuditEntry[]; total: number; page: number; size: number }
interface Facets { actions: string[]; entityTypes: string[] }

/** Who did what and when. Read-only: records can be searched and filtered, never edited or removed. */
@Component({
  selector: 'lx-audit-trail',
  imports: [Pager, ReactiveFormsModule, DatePipe],
  template: `
    <section class="mx-auto max-w-7xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">Audit trail</h1>
      <p class="text-navy/70">A permanent record of sensitive actions. Entries cannot be changed or deleted. Only counts and references are kept, never the content of messages or documents.</p>

      <form class="lx-card mt-6 grid gap-3 sm:grid-cols-2 lg:grid-cols-4" [formGroup]="filters" (ngSubmit)="apply()">
        <div class="lg:col-span-2"><label class="lx-label" for="au-q">Search</label>
          <input id="au-q" class="lx-input" formControlName="q" placeholder="Action, person, reference or detail" /></div>
        <div><label class="lx-label" for="au-actor">Done by (email)</label><input id="au-actor" class="lx-input" formControlName="actor" /></div>
        <div><label class="lx-label" for="au-action">Action</label>
          <select id="au-action" class="lx-input" formControlName="action"><option value="">All actions</option>
            @for (a of facets().actions; track a) { <option [value]="a">{{ a }}</option> }</select></div>
        <div><label class="lx-label" for="au-type">Kind of record</label>
          <select id="au-type" class="lx-input" formControlName="entityType"><option value="">All records</option>
            @for (t of facets().entityTypes; track t) { <option [value]="t">{{ t }}</option> }</select></div>
        <div><label class="lx-label" for="au-outcome">Result</label>
          <select id="au-outcome" class="lx-input" formControlName="outcome"><option value="">Any result</option>
            <option value="SUCCESS">Succeeded</option><option value="FAILURE">Failed</option></select></div>
        <div><label class="lx-label" for="au-from">From</label><input id="au-from" type="date" class="lx-input" formControlName="from" /></div>
        <div><label class="lx-label" for="au-to">To</label><input id="au-to" type="date" class="lx-input" formControlName="to" /></div>
        <div class="flex items-end gap-2 sm:col-span-2 lg:col-span-4">
          <button class="lx-btn-primary" type="submit">Search</button>
          <button class="lx-btn-ghost" type="button" (click)="clear()">Clear</button>
          <button class="lx-btn-ghost ml-auto" type="button" (click)="exportFile('csv')" [disabled]="exporting()">Download as spreadsheet</button>
          <button class="lx-btn-ghost" type="button" (click)="exportFile('pdf')" [disabled]="exporting()">Download as PDF</button>
        </div>
      </form>

      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <div class="lx-card mt-6 overflow-x-auto p-0">
        <table class="lx-table">
          <thead><tr><th class="p-3">When</th><th class="p-3">Done by</th><th class="p-3">Action</th><th class="p-3">Record</th><th class="p-3">Result</th><th class="p-3">Details</th></tr></thead>
          <tbody>
            @for (e of data().items; track e.id) {
              <tr class="border-t border-navy/10 align-top">
                <td class="p-3 whitespace-nowrap">{{ e.occurredAt | date: 'medium' }}</td>
                <td class="p-3">{{ e.actorEmail || 'System' }}@if (e.ipAddress) { <span class="block text-xs text-navy/70">{{ e.ipAddress }}</span> }</td>
                <td class="p-3 font-mono text-xs">{{ e.action }}</td>
                <td class="p-3">{{ e.entityType || '-' }}@if (e.entityId) { <span class="block break-all font-mono text-xs text-navy/70">{{ e.entityId }}</span> }</td>
                <td class="p-3"><span [class]="e.outcome === 'SUCCESS' ? 'text-success' : 'text-danger'">{{ e.outcome === 'SUCCESS' ? 'Succeeded' : 'Failed' }}</span></td>
                <td class="p-3 font-mono text-xs break-all">{{ e.details || '-' }}</td>
              </tr>
            } @empty {
              <tr><td class="p-6 text-center text-navy/70" colspan="6">{{ loading() ? 'Loading…' : 'No entries match.' }}</td></tr>
            }
          </tbody>
        </table>
        <lx-pager [page]="data().page" [size]="data().size" [total]="data().total" (pageChange)="goto($event)" (sizeChange)="resize($event)" />
      </div>
    </section>
  `,
})
export class AuditTrail {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder);
  protected readonly data = signal<AuditPage>({ items: [], total: 0, page: 0, size: 25 });
  protected readonly facets = signal<Facets>({ actions: [], entityTypes: [] });
  protected readonly loading = signal(false);
  protected readonly exporting = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly filters = this.fb.nonNullable.group({ q: '', actor: '', action: '', entityType: '', outcome: '', from: '', to: '' });
  private size = 25;
  private seq = 0;

  constructor() {
    this.api.get<Facets>('/audit/facets').subscribe({ next: (f) => this.facets.set(f), error: () => undefined });
    this.load(0);
  }

  protected apply(): void { this.load(0); }
  protected clear(): void { this.filters.reset(); this.load(0); }
  protected goto(page: number): void { this.load(page); }
  protected resize(size: number): void { this.size = size; this.load(0); }

  private query(page?: number): URLSearchParams {
    const params = new URLSearchParams();
    if (page !== undefined) { params.set('page', String(page)); params.set('size', String(this.size)); }
    for (const [k, v] of Object.entries(this.filters.getRawValue())) if (v.trim()) params.set(k, v.trim());
    return params;
  }

  /** Downloads what the current filters match (the newest 5000 entries). */
  protected exportFile(ext: 'csv' | 'pdf'): void {
    this.exporting.set(true);
    this.api.blob(`/audit/export.${ext}?${this.query()}`).subscribe({
      next: (r) => { saveBlob(r.body as Blob, `audit-trail.${ext}`); this.exporting.set(false); },
      error: (e) => { this.error.set(errorMessage(e)); this.exporting.set(false); },
    });
  }

  private load(page: number): void {
    const params = this.query(page);
    const mine = ++this.seq;
    this.loading.set(true);
    this.error.set(null);
    this.api.get<AuditPage>(`/audit?${params}`).subscribe({
      next: (r) => { if (mine === this.seq) { this.data.set(r); this.loading.set(false); } },
      error: (e) => { if (mine === this.seq) { this.error.set(errorMessage(e)); this.loading.set(false); } },
    });
  }
}

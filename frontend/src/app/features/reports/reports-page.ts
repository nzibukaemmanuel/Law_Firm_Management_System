import { Component, computed, inject, signal } from '@angular/core';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { ReportData, ReportSection, rwf } from '../../core/legal-models';
import { ClientPaging } from '../../core/ui/client-paging';
import { Pager } from '../../core/ui/pager';

interface Kind { key: 'operations' | 'finance' | 'staff'; label: string; perm: string; money: boolean; }
const KINDS: Kind[] = [
  { key: 'operations', label: 'Operations', perm: 'REPORT_OPERATIONS', money: false },
  { key: 'finance', label: 'Finance', perm: 'REPORT_FINANCE', money: true },
  { key: 'staff', label: 'Staff time', perm: 'REPORT_STAFF', money: false },
];

/** Firm reports built from live data, shown as tables (accessible by default) with a CSV download. */
@Component({
  selector: 'lx-reports',
  imports: [Pager],
  template: `
    <section class="mx-auto max-w-5xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Reports</h1>
          <p class="text-navy/60">Figures are calculated from current records. CSV downloads are recorded in the audit log.</p></div>
        @if (report()) { <button class="lx-btn-ghost" type="button" (click)="download()">Download CSV</button> }
      </div>
      <div class="mt-5 flex gap-2" role="tablist" aria-label="Reports">
        @for (k of kinds(); track k.key) {
          <button type="button" role="tab" [attr.aria-selected]="kind()?.key === k.key" [class]="kind()?.key === k.key ? 'lx-btn-primary' : 'lx-btn-ghost'" (click)="open(k)">{{ k.label }}</button>
        }
      </div>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @for (s of report()?.sections ?? []; track s.heading) {
        <div class="lx-card mt-4 overflow-x-auto p-0">
          <h2 class="border-b border-navy/10 bg-soft px-4 py-3 text-sm font-semibold text-navy">{{ s.heading }}</h2>
          <table class="lx-table">
            <thead><tr>@for (c of s.columns; track $index) { <th class="px-4 py-2" [class.text-right]="$index > 0">{{ c }}</th> }</tr></thead>
            <tbody>@for (r of pagingFor(s).rows(); track r.label) {
              <tr class="border-t border-navy/5"><td class="px-4 py-2">{{ r.label }}</td><td class="px-4 py-2 text-right tabular-nums">{{ cell(s, 1, r.a) }}</td><td class="px-4 py-2 text-right tabular-nums">{{ cell(s, 2, r.b) }}</td></tr>
            } @empty { <tr><td colspan="3" class="px-4 py-6 text-center text-navy/60">No data yet.</td></tr> }</tbody>
          </table>
          @let pg = pagingFor(s);
          <lx-pager [page]="pg.page()" [size]="pg.size()" [total]="pg.total()" (pageChange)="pg.goto($event)" (sizeChange)="pg.setSize($event)" />
        </div>
      }
    </section>
  `,
})
export class ReportsPage {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  protected readonly kinds = computed(() => KINDS.filter((k) => this.auth.hasAny([k.perm])));
  protected readonly kind = signal<Kind | null>(null);
  protected readonly report = signal<ReportData | null>(null);
  protected readonly error = signal<string | null>(null);

  constructor() { const first = this.kinds()[0]; if (first) this.open(first); }

  protected open(k: Kind): void {
    this.kind.set(k);
    this.report.set(null);
    this.api.get<ReportData>(`/reports/${k.key}`).subscribe({ next: (r) => { this.report.set(r); this.error.set(null); }, error: (e) => this.error.set(errorMessage(e)) });
  }

  /** Money columns in the finance report are francs; the empty third column of single-value tables is hidden. */
  private readonly sectionPaging = new Map<string, ClientPaging<ReportSection['rows'][number]>>();

  /** One pager per report section, kept while the section is on screen. */
  protected pagingFor(s: ReportSection): ClientPaging<ReportSection['rows'][number]> {
    let p = this.sectionPaging.get(s.heading);
    if (!p) { p = new ClientPaging(() => this.report()?.sections.find((x) => x.heading === s.heading)?.rows ?? []); this.sectionPaging.set(s.heading, p); }
    return p;
  }

  protected cell(s: ReportSection, col: 1 | 2, v: number): string {
    if (!s.columns[col]) return '';
    if (this.kind()?.key === 'finance') {
      const isCount = s.columns[col] === 'Invoices' || s.columns[col] === 'Entries';
      return isCount ? String(v) : rwf(v);
    }
    if (this.kind()?.key === 'staff') return (v / 100).toFixed(2);
    return String(v);
  }

  protected download(): void {
    const k = this.kind();
    if (!k) return;
    this.api.blob(`/reports/${k.key}.csv`).subscribe({ next: (r) => saveBlob(r.body as Blob, `${k.key}-report.csv`), error: (e) => this.error.set(errorMessage(e)) });
  }
}

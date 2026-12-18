import { Component, computed, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { ReportData, ReportSection, rwf } from '../../core/legal-models';
import { ClientPaging } from '../../core/ui/client-paging';
import { Pager } from '../../core/ui/pager';
import { RowAction, RowMenu } from '../../core/ui/row-menu';

interface Kind { key: 'operations' | 'finance' | 'staff'; label: string; perm: string; money: boolean; }
const KINDS: Kind[] = [
  { key: 'operations', label: 'Operations', perm: 'REPORT_OPERATIONS', money: false },
  { key: 'finance', label: 'Finance', perm: 'REPORT_FINANCE', money: true },
  { key: 'staff', label: 'Staff time', perm: 'REPORT_STAFF', money: false },
];

/** Firm reports built from live data, shown as tables (accessible by default) with a CSV download. */
@Component({
  selector: 'lx-reports',
  imports: [Pager, RowMenu, RouterLink],
  template: `
    <section class="mx-auto max-w-7xl" aria-labelledby="reports-title">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 id="reports-title" class="font-serif text-2xl font-semibold text-navy sm:text-3xl">Reports</h1>
          <p class="text-sm text-navy/70">Figures are calculated from current records. Exports are recorded in the audit log. <a routerLink="/reports/scheduled" class="font-medium text-slate underline">Scheduled reports</a></p></div>
        @if (report()) {
          <lx-row-menu icon="download" triggerText="Export" label="Export report" [width]="240" [actions]="exportActions" (selected)="download($event)"
                       triggerClass="lx-btn-ghost" />
        }
      </div>
      <div class="mt-5 flex flex-wrap gap-2" role="tablist" aria-label="Reports">
        @for (k of kinds(); track k.key) {
          <button type="button" role="tab" [attr.aria-selected]="kind()?.key === k.key" [class]="kind()?.key === k.key ? 'lx-btn-primary' : 'lx-btn-ghost'" (click)="open(k)">{{ k.label }}</button>
        }
      </div>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (report(); as rep) {
        <div class="mt-6">
          <div class="mb-4 flex flex-wrap gap-x-1 border-b-2 border-navy/10" role="tablist" aria-label="Report tables" (keydown)="onTabKey($event, rep.sections.length)">
            @for (s of rep.sections; track s.heading; let i = $index) {
              <button type="button" role="tab" [id]="'rt-' + i" [attr.aria-selected]="section() === i" [attr.aria-controls]="'rp-' + i" [attr.tabindex]="section() === i ? 0 : -1"
                      class="-mb-0.5 border-b-4 px-3 py-2.5 text-sm font-bold leading-tight transition sm:px-4"
                      [class]="section() === i ? 'border-gold text-navy' : 'border-transparent text-navy/70 hover:border-navy/20 hover:text-navy'" (click)="section.set(i)">{{ s.heading }}</button>
            }
          </div>
          @if (current(); as s) {
            <div class="lx-card overflow-hidden p-0"><div role="tabpanel" [id]="'rp-' + section()" [attr.aria-labelledby]="'rt-' + section()" class="overflow-x-auto">
              <table class="lx-table">
                <caption class="sr-only">{{ s.heading }}</caption>
                <thead><tr>@for (c of shownColumns(s); track $index) { <th class="px-4 py-2" [class.text-right]="$index > 0">{{ c }}</th> }</tr></thead>
                <tbody>@for (r of paging().rows(); track r.label) {
                  <tr><td class="px-4 py-2">{{ r.label }}</td>
                    @if (s.columns[1]) { <td class="px-4 py-2 text-right tabular-nums">{{ cell(s, 1, r.a) }}</td> }
                    @if (s.columns[2]) { <td class="px-4 py-2 text-right tabular-nums">{{ cell(s, 2, r.b) }}</td> }</tr>
                } @empty { <tr><td [attr.colspan]="shownColumns(s).length" class="px-4 py-6 text-center text-navy/70">No data yet.</td></tr> }</tbody>
              </table>
              <lx-pager [hideWhenFits]="true" [page]="paging().page()" [size]="paging().size()" [total]="paging().total()" (pageChange)="paging().goto($event)" (sizeChange)="paging().setSize($event)" />
            </div></div>
          }
        </div>
      } @else if (!error()) { <div class="lx-card mt-4 h-40 animate-pulse motion-reduce:animate-none"></div> }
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
  /** Which table of the report is showing (one at a time, as tabs). */
  protected readonly section = signal(0);
  protected readonly current = computed(() => this.report()?.sections[this.section()] ?? null);
  private readonly pagings = new Map<string, ClientPaging<ReportSection['rows'][number]>>();
  protected readonly exportActions: RowAction[] = [
    { id: 'xlsx', label: 'Excel (.xlsx)', icon: 'sheet' },
    { id: 'pdf', label: 'PDF (.pdf)', icon: 'document' },
    { id: 'csv', label: 'CSV (.csv)', icon: 'download' },
  ];

  constructor() { const first = this.kinds()[0]; if (first) this.open(first); }

  protected open(k: Kind): void {
    this.kind.set(k);
    this.report.set(null);
    this.section.set(0);
    this.pagings.clear();
    this.api.get<ReportData>(`/reports/${k.key}`).subscribe({ next: (r) => { this.report.set(r); this.error.set(null); }, error: (e) => this.error.set(errorMessage(e)) });
  }

  /** Pager state for the table on show; kept per table so switching tabs and back keeps the page. */
  protected paging(): ClientPaging<ReportSection['rows'][number]> {
    const heading = this.current()?.heading ?? '';
    let p = this.pagings.get(heading);
    if (!p) { p = new ClientPaging(() => this.report()?.sections.find((x) => x.heading === heading)?.rows ?? []); this.pagings.set(heading, p); }
    return p;
  }

  /** Tables with a single figure have a blank third heading; it is not shown. */
  protected shownColumns(s: ReportSection): string[] { return s.columns.filter((c) => !!c); }

  protected onTabKey(e: KeyboardEvent, count: number): void {
    const move = e.key === 'ArrowRight' ? 1 : e.key === 'ArrowLeft' ? -1 : e.key === 'Home' ? -count : e.key === 'End' ? count : 0;
    if (!move) return;
    e.preventDefault();
    const next = Math.abs(move) === count ? (move < 0 ? 0 : count - 1) : (this.section() + move + count) % count;
    this.section.set(next);
    queueMicrotask(() => document.getElementById('rt-' + next)?.focus());
  }

  protected cell(s: ReportSection, col: 1 | 2, v: number): string {
    if (!s.columns[col]) return '';
    if (this.kind()?.key === 'finance') {
      const isCount = s.columns[col] === 'Invoices' || s.columns[col] === 'Entries' || s.columns[col] === 'Payments';
      return isCount ? String(v) : rwf(v);
    }
    if (this.kind()?.key === 'staff') return (v / 100).toFixed(2);
    return String(v);
  }

  /** Downloads the whole report (every table) as Excel, PDF or CSV. The server records each export in the audit log. */
  protected download(format: string): void {
    const k = this.kind();
    if (!k) return;
    this.api.blob(`/reports/${k.key}.${format}`).subscribe({ next: (r) => saveBlob(r.body as Blob, `${k.key}-report.${format}`), error: (e) => this.error.set(errorMessage(e)) });
  }
}

import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { debounceTime, merge } from 'rxjs';
import { downloadFile } from '../../core/ui/list-export';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { Category, MATTER_STATUSES, MatterSummary, pretty, STATUS_BADGE } from '../../core/legal-models';
import { PageResponse } from '../../core/models';
import { Pager } from '../../core/ui/pager';
import { RowMenu } from '../../core/ui/row-menu';
import { LxSelect } from '../../core/ui/lx-select';

@Component({
  selector: 'lx-matters-list',
  imports: [LxSelect, Pager, RowMenu, ReactiveFormsModule, RouterLink, DatePipe],
  template: `
    <section class="mx-auto max-w-7xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Matters</h1>
          <p class="text-navy/70">{{ canReadAll() ? 'All matters in the firm.' : 'Matters you are assigned to.' }}</p></div>
        <div class="flex gap-2">
          <button class="lx-btn-ghost" type="button" (click)="exportFile('csv')" [disabled]="exporting()">Download as spreadsheet</button>
          <button class="lx-btn-ghost" type="button" (click)="exportFile('pdf')" [disabled]="exporting()">Download as PDF</button>
          @if (canWrite()) { <a class="lx-btn-primary" routerLink="/matters/new">New matter</a> }
        </div>
      </div>

      <div class="mt-6 flex flex-wrap gap-3">
        <input class="lx-input max-w-xs" type="search" [formControl]="q" placeholder="Search title, reference, case no., client" aria-label="Search matters" />
        <select class="lx-input max-w-[11rem]" [formControl]="status" aria-label="Filter by status">
          <option value="">Not archived</option>@for (s of statuses; track s) { <option [value]="s">{{ pretty(s) }}</option> }
        </select>
        <select class="lx-input max-w-[13rem]" [formControl]="category" aria-label="Filter by category">
          <option value="">All categories</option>@for (c of categories(); track c.id) { <option [value]="c.id">{{ c.name }}</option> }
        </select>
        <select class="lx-input max-w-[10rem]" [formControl]="priority" aria-label="Filter by priority">
          <option value="">All priorities</option><option value="LOW">Low</option><option value="MEDIUM">Medium</option><option value="HIGH">High</option><option value="URGENT">Urgent</option>
        </select>
      </div>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <div class="lx-card mt-4 overflow-x-auto p-0">
        <table class="lx-table">
          <thead class="border-b border-navy/10 bg-soft text-xs uppercase tracking-wide text-navy/70">
            <tr><th class="px-4 py-3">Matter</th><th class="px-4 py-3">Client</th><th class="px-4 py-3">Category</th><th class="px-4 py-3">Lead</th><th class="px-4 py-3">Status</th><th class="px-4 py-3">Updated</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr>
          </thead>
          <tbody>
            @if (loading()) {
              @for (i of [1,2,3,4]; track i) { <tr><td colspan="7" class="px-4 py-4"><div class="h-4 animate-pulse rounded bg-navy/10"></div></td></tr> }
            } @else {
              @for (m of data()?.items; track m.id) {
                <tr class="border-b border-navy/5 last:border-0 hover:bg-soft/60">
                  <td class="px-4 py-3"><a [routerLink]="['/matters', m.id]" class="font-medium text-navy hover:text-gold-dark">{{ m.title }}</a>
                    <p class="text-xs text-navy/70">{{ m.reference }}{{ m.priority === 'URGENT' || m.priority === 'HIGH' ? ' - ' + pretty(m.priority) + ' priority' : '' }}</p></td>
                  <td class="px-4 py-3">{{ m.clientName || '-' }}</td>
                  <td class="px-4 py-3 text-navy/70">{{ m.category?.name || '-' }}</td>
                  <td class="px-4 py-3 text-navy/70">{{ m.leadLawyer || '-' }}</td>
                  <td class="px-4 py-3"><span [class]="badge(m.status)">{{ pretty(m.status) }}</span></td>
                  <td class="px-4 py-3 text-navy/70">{{ m.updatedAt | date: 'mediumDate' }}</td>
                  <td class="lx-actions"><lx-row-menu [actions]="[{ id: 'open', label: 'Open matter', icon: 'eye', link: ['/matters', m.id] }, { id: 'client', label: 'View client', icon: 'users', link: ['/clients', m.clientId] }]" [label]="'Actions for ' + m.title" /></td>
                </tr>
              } @empty { <tr><td colspan="7" class="px-4 py-10 text-center text-navy/70">No matters match your filters.</td></tr> }
            }
          </tbody>
        </table>
        @if (data(); as d) { <lx-pager [page]="d.page" [size]="size()" [total]="d.totalElements" (pageChange)="goto($event)" (sizeChange)="setSize($event)" /> }
      </div>
    </section>
  `,
})
export class MattersList {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  protected readonly pretty = pretty;
  protected readonly statuses = MATTER_STATUSES;
  protected readonly canWrite = computed(() => this.auth.hasAny(['MATTER_WRITE']));
  protected readonly canReadAll = computed(() => this.auth.hasAny(['MATTER_READ_ALL']));
  protected readonly q = new FormControl('', { nonNullable: true });
  protected readonly status = new FormControl('', { nonNullable: true });
  protected readonly category = new FormControl('', { nonNullable: true });
  protected readonly priority = new FormControl('', { nonNullable: true });
  protected readonly data = signal<PageResponse<MatterSummary> | null>(null);
  protected readonly categories = signal<Category[]>([]);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly exporting = signal(false);
  private page = 0;

  constructor() {
    merge(this.q.valueChanges.pipe(debounceTime(300)), this.status.valueChanges, this.category.valueChanges, this.priority.valueChanges)
      .pipe(takeUntilDestroyed()).subscribe(() => { this.page = 0; this.load(); });
    this.api.get<Category[]>('/matter-categories').subscribe({ next: (c) => this.categories.set(c), error: () => undefined });
    this.load();
  }

  /** The matters the filters match and this person may open (up to 5000), as a spreadsheet. */
  protected exportFile(ext: 'csv' | 'pdf'): void {
    this.exporting.set(true);
    downloadFile(this.api, `/exports/matters.${ext}`, { q: this.q.value, status: this.status.value, category: this.category.value, priority: this.priority.value }, `matters.${ext}`,
      (e) => { this.exporting.set(false); this.error.set(e); });
  }

  protected badge(s: string): string { return STATUS_BADGE[s] ?? 'lx-badge-neutral'; }
  protected readonly size = signal(10);
  protected goto(p: number): void { this.page = p; this.load(); }
  protected setSize(n: number): void { this.size.set(n); this.page = 0; this.load(); }

  private load(): void {
    this.loading.set(true);
    const params = new URLSearchParams({ page: String(this.page), size: String(this.size()), q: this.q.value.trim(), status: this.status.value,
      category: this.category.value, priority: this.priority.value });
    this.api.get<PageResponse<MatterSummary>>(`/matters?${params}`).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); this.error.set(null); },
      error: (e) => { this.loading.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

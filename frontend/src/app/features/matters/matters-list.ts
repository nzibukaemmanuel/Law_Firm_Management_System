import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { debounceTime, merge } from 'rxjs';
import { downloadFile } from '../../core/ui/list-export';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { Category, LawyerOption, MATTER_STATUSES, MatterSummary, pretty, STATUS_BADGE } from '../../core/legal-models';
import { PageResponse } from '../../core/models';
import { Pager } from '../../core/ui/pager';
import { RowMenu } from '../../core/ui/row-menu';
import { LxSelect } from '../../core/ui/lx-select';
import { Modal } from '../../core/ui/modal';

interface BulkItem { matterId: string; reference: string; done: boolean; message: string | null }
interface BulkResult { requested: number; done: number; failed: number; items: BulkItem[] }
interface SavedView { name: string; q: string; status: string; category: string; priority: string }
export const VIEWS_KEY = 'lexora.matterViews';

@Component({
  selector: 'lx-matters-list',
  imports: [LxSelect, Pager, RowMenu, ReactiveFormsModule, RouterLink, DatePipe, Modal],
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
      <div class="mt-3 flex flex-wrap items-center gap-2 text-sm">
        @if (views().length) {
          <label class="sr-only" for="mv-pick">Saved views</label>
          <select id="mv-pick" class="lx-input max-w-[13rem]" (change)="applyView($any($event.target).value)"><option value="">Saved views</option>@for (v of views(); track v.name) { <option [value]="v.name">{{ v.name }}</option> }</select>
        }
        <input class="lx-input max-w-[12rem]" [formControl]="viewName" placeholder="Name this view" aria-label="Name for the saved view" maxlength="40" />
        <button class="lx-btn-ghost" type="button" (click)="saveView()" [disabled]="!viewName.value.trim()">Save view</button>
        @if (picked(); as v) { <button class="lx-btn-ghost" type="button" (click)="deleteView(v)">Delete '{{ v }}'</button> }
      </div>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }
      @if (canAssign() && !selected().size) {
        <p class="mt-3 text-sm text-navy/70">Tick matters to hand them over, or <button class="underline" type="button" (click)="openHandOverAll()">hand over every open matter of a lawyer who is leaving</button>.</p>
      }
      @if (selected().size) {
        <div class="mt-4 flex flex-wrap items-center gap-3 rounded-lg bg-navy/5 p-3 text-sm" role="region" aria-label="Bulk actions">
          <span class="font-medium">{{ selected().size }} selected</span>
          <button class="lx-btn-primary" type="button" (click)="openHandOver()">Hand over to another lead</button>
          <button class="lx-btn-ghost" type="button" (click)="clearSelection()">Clear selection</button>
        </div>
      }

      <div class="lx-card mt-4 overflow-x-auto p-0">
        <table class="lx-table">
          <thead class="border-b border-navy/10 bg-soft text-xs uppercase tracking-wide text-navy/70">
            <tr>@if (canAssign()) { <th class="w-10 px-4 py-3"><input type="checkbox" aria-label="Select all matters on this page" [checked]="allOnPage()" (change)="togglePage($any($event.target).checked)" /></th> }<th class="px-4 py-3">Matter</th><th class="px-4 py-3">Client</th><th class="px-4 py-3">Category</th><th class="px-4 py-3">Lead</th><th class="px-4 py-3">Status</th><th class="px-4 py-3">Updated</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr>
          </thead>
          <tbody>
            @if (loading()) {
              @for (i of [1,2,3,4]; track i) { <tr><td colspan="7" class="px-4 py-4"><div class="h-4 animate-pulse rounded bg-navy/10"></div></td></tr> }
            } @else {
              @for (m of data()?.items; track m.id) {
                <tr class="border-b border-navy/5 last:border-0 hover:bg-soft/60">
                  @if (canAssign()) { <td class="px-4 py-3"><input type="checkbox" [attr.aria-label]="'Select ' + m.title" [checked]="selected().has(m.id)" (change)="toggle(m.id)" /></td> }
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

    @if (handOver()) {
      <lx-modal heading="Hand over matters" (closed)="handOver.set(false)">
        @if (result(); as r) {
          <p class="text-sm" role="status">{{ r.done }} of {{ r.requested }} matter(s) handed over.</p>
          @if (r.failed) {
            <ul class="mt-3 max-h-48 list-disc space-y-1 overflow-y-auto pl-5 text-sm">
              @for (i of failures(r); track i.matterId) { <li><strong>{{ i.reference }}</strong>: {{ i.message }}</li> }
            </ul>
          }
          <div class="mt-4 flex justify-end"><button class="lx-btn-primary" type="button" (click)="handOver.set(false)">Done</button></div>
        } @else {
          @if (fromMode()) {
            <label class="lx-label" for="bk-from">Lawyer who is leaving</label>
            <select id="bk-from" class="lx-input" [value]="fromLead()" (change)="fromLead.set($any($event.target).value)">
              <option value="">Choose a lawyer</option>@for (l of lawyers(); track l.id) { <option [value]="l.id">{{ l.fullName }}</option> }
            </select>
            <p class="mt-2 text-sm">Every open matter this lawyer leads moves to the new lead.</p>
          } @else {
            <p class="text-sm">{{ selected().size }} matter(s) will move to the lead you choose. Supporting lawyers stay on each matter.</p>
          }
          <label class="lx-label mt-3" for="bk-lead">New lead lawyer</label>
          <select id="bk-lead" class="lx-input" [value]="newLead()" (change)="newLead.set($any($event.target).value)">
            <option value="">Choose a lawyer</option>@for (l of leads(); track l.id) { <option [value]="l.id">{{ l.fullName }}</option> }
          </select>
          <label class="mt-3 flex items-center gap-2 text-sm"><input type="checkbox" [checked]="keepPrevious()" (change)="keepPrevious.set($any($event.target).checked)" />Keep the previous lead on as a supporting lawyer</label>
          <label class="mt-2 flex items-center gap-2 text-sm"><input type="checkbox" [checked]="moveTasks()" (change)="moveTasks.set($any($event.target).checked)" />Move the previous lead's open tasks to the new lead</label>
          @if (formError()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
          <div class="mt-4 flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="handOver.set(false)">Cancel</button>
            <button class="lx-btn-primary" type="button" [disabled]="busy()" (click)="confirmHandOver()">Hand over</button></div>
        }
      </lx-modal>
    }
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
  protected readonly canAssign = computed(() => this.auth.hasAny(['MATTER_ASSIGN', 'MATTER_WRITE']));
  protected readonly selected = signal<ReadonlySet<string>>(new Set());
  protected readonly allOnPage = computed(() => { const items = this.data()?.items ?? []; return items.length > 0 && items.every((m) => this.selected().has(m.id)); });
  protected readonly handOver = signal(false);
  protected readonly lawyers = signal<LawyerOption[]>([]);
  protected readonly leads = computed(() => this.lawyers().filter((l) => l.canLead));
  protected readonly newLead = signal('');
  protected readonly fromMode = signal(false);
  protected readonly fromLead = signal('');
  protected readonly keepPrevious = signal(true);
  protected readonly moveTasks = signal(true);
  protected readonly busy = signal(false);
  protected readonly formError = signal<string | null>(null);
  protected readonly result = signal<BulkResult | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly views = signal<SavedView[]>(readViews());
  protected readonly picked = signal('');
  protected readonly viewName = new FormControl('', { nonNullable: true });

  constructor() {
    merge(this.q.valueChanges.pipe(debounceTime(300)), this.status.valueChanges, this.category.valueChanges, this.priority.valueChanges)
      .pipe(takeUntilDestroyed()).subscribe(() => { this.page = 0; this.load(); });
    this.api.get<Category[]>('/matter-categories').subscribe({ next: (c) => this.categories.set(c), error: () => undefined });
    this.load();
  }

  protected toggle(id: string): void {
    const next = new Set(this.selected());
    if (!next.delete(id)) next.add(id);
    this.selected.set(next);
  }

  protected togglePage(on: boolean): void {
    const next = new Set(this.selected());
    for (const m of this.data()?.items ?? []) { if (on) next.add(m.id); else next.delete(m.id); }
    this.selected.set(next);
  }

  protected clearSelection(): void { this.selected.set(new Set()); }

  protected failures(r: BulkResult): BulkItem[] { return r.items.filter((i) => !i.done); }

  protected openHandOverAll(): void { this.fromMode.set(true); this.fromLead.set(''); this.prepareHandOver(); }

  protected openHandOver(): void { this.fromMode.set(false); this.prepareHandOver(); }

  private prepareHandOver(): void {
    this.result.set(null);
    this.formError.set(null);
    this.newLead.set('');
    this.api.get<LawyerOption[]>('/matters/assignable-lawyers').subscribe({ next: (l) => { this.lawyers.set(l); this.handOver.set(true); }, error: (e) => this.error.set(errorMessage(e)) });
  }

  protected confirmHandOver(): void {
    if (!this.newLead()) { this.formError.set('Choose the lawyer who takes over'); return; }
    if (this.fromMode() && !this.fromLead()) { this.formError.set('Choose the lawyer who is leaving'); return; }
    if (this.fromMode() && this.fromLead() === this.newLead()) { this.formError.set('Choose a different lawyer to take over'); return; }
    this.busy.set(true);
    this.formError.set(null);
    const who = this.fromMode() ? { fromUserId: this.fromLead() } : { matterIds: [...this.selected()] };
    this.api.post<BulkResult>('/matters/bulk-reassign', { ...who, newLeadUserId: this.newLead(),
      keepPreviousLead: this.keepPrevious(), moveOpenTasks: this.moveTasks() }).subscribe({
      next: (r) => {
        this.busy.set(false);
        this.result.set(r);
        this.selected.set(new Set(r.items.filter((i) => !i.done).map((i) => i.matterId)));
        this.notice.set(`${r.done} matter(s) handed over.`);
        this.load();
      },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }

  protected saveView(): void {
    const name = this.viewName.value.trim();
    if (!name) return;
    const v: SavedView = { name, q: this.q.value, status: this.status.value, category: this.category.value, priority: this.priority.value };
    const next = [...this.views().filter((x) => x.name !== name), v].slice(-20);
    this.views.set(next);
    writeViews(next);
    this.viewName.setValue('');
    this.picked.set(name);
  }

  protected applyView(name: string): void {
    this.picked.set(name);
    const v = this.views().find((x) => x.name === name);
    if (!v) return;
    this.q.setValue(v.q, { emitEvent: false });
    this.status.setValue(v.status, { emitEvent: false });
    this.category.setValue(v.category, { emitEvent: false });
    this.priority.setValue(v.priority, { emitEvent: false });
    this.page = 0;
    this.load();
  }

  protected deleteView(name: string): void {
    const next = this.views().filter((x) => x.name !== name);
    this.views.set(next);
    writeViews(next);
    this.picked.set('');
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

/** Saved filter combinations live in this browser only; they hold no client data. */
function readViews(): SavedView[] {
  try {
    const raw = JSON.parse(localStorage.getItem(VIEWS_KEY) ?? '[]');
    return Array.isArray(raw) ? raw.filter((v) => v && typeof v.name === 'string').slice(0, 20) : [];
  } catch { return []; }
}
function writeViews(v: SavedView[]): void {
  try { localStorage.setItem(VIEWS_KEY, JSON.stringify(v)); } catch { /* storage full or blocked: views just are not kept */ }
}

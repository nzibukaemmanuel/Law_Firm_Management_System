import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router } from '@angular/router';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { LawyerOption, MatterSummary, TaskDetail, TaskItem, pretty } from '../../core/legal-models';
import { PageResponse } from '../../core/models';
import { PageResult, ServerPaging } from '../../core/ui/server-paging';
import { TableSearch } from '../../core/ui/table-search';
import { DateRange } from '../../core/ui/date-range';
import { Modal } from '../../core/ui/modal';
import { Pager } from '../../core/ui/pager';
import { RowAction, RowMenu } from '../../core/ui/row-menu';
import { LxSelect } from '../../core/ui/lx-select';

const STATUSES = ['OPEN', 'IN_PROGRESS', 'DONE', 'CANCELLED'];
const PRIORITIES = ['LOW', 'NORMAL', 'HIGH', 'URGENT'];
const PRIORITY_BADGE: Record<string, string> = { URGENT: 'lx-badge-bad', HIGH: 'lx-badge-warn', NORMAL: 'lx-badge-neutral', LOW: 'lx-badge-neutral' };
const SCOPES = [['mine', 'Assigned to me'], ['created', 'Created by me'], ['all', 'Everything I can see']] as const;

@Component({
  selector: 'lx-tasks',
  imports: [TableSearch, LxSelect, DateRange, Pager, RowMenu, ReactiveFormsModule, DatePipe, Modal],
  template: `
    <section class="mx-auto max-w-7xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Tasks</h1>
          <p class="text-navy/70">Work assigned to you and tasks you have delegated.</p></div>
        @if (canWrite()) { <button class="lx-btn-primary" type="button" (click)="openCreate()">New task</button> }
      </div>

      <div class="mt-5 flex flex-wrap items-end gap-x-2 gap-y-3" role="group" aria-label="Filter tasks">
        <lx-table-search class="mb-0! w-72" [paging]="paging" />
        @for (s of scopes; track s[0]) {
          <button type="button" [class]="scope() === s[0] ? 'lx-btn-primary' : 'lx-btn-ghost'" [attr.aria-pressed]="scope() === s[0]" (click)="setScope(s[0])">{{ s[1] }}</button>
        }
        <span class="mx-1 hidden h-10 w-px bg-navy/15 sm:block" aria-hidden="true"></span>
        <div><label class="lx-label" for="tf-p">Priority</label>
          <select id="tf-p" class="lx-input w-40" (change)="setPriority($any($event.target).value)">
            <option value="" [selected]="!priority()">All priorities</option>@for (p of priorities; track p) { <option [value]="p" [selected]="priority() === p">{{ pretty(p) }}</option> }</select></div>
        <div><span class="lx-label" id="tf-dl">Due date</span>
          <lx-date-range idPrefix="tf" startLabel="Due from" endLabel="Due to" [from]="dueFrom()" [to]="dueTo()" (fromChange)="setRange('from', $event)" (toChange)="setRange('to', $event)" /></div>
        @if (filtered()) { <button type="button" class="lx-btn-ghost" (click)="clearFilters()">Clear filters</button> }
        <label class="ml-auto flex h-10 items-center gap-2 text-sm"><input type="checkbox" [checked]="overdue()" (change)="setOverdue($any($event.target).checked)" /> Overdue only</label>
      </div>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <div class="lx-card mt-4 overflow-x-auto p-0">
        <table class="lx-table">
          <thead class="border-b border-navy/10 bg-soft text-xs uppercase tracking-wide text-navy/70">
            <tr><th class="px-4 py-3">Task</th><th class="px-4 py-3">Matter</th><th class="px-4 py-3">Assignee</th><th class="px-4 py-3">Due</th><th class="px-4 py-3">Priority</th><th class="px-4 py-3">Status</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr>
          </thead>
          <tbody>
            @for (t of paging.rows(); track t.id) {
              <tr class="cursor-pointer border-b border-navy/5 last:border-0 hover:bg-soft/60" tabindex="0" (click)="view(t.id)" (keydown.enter)="view(t.id)">
                <td class="whitespace-nowrap px-4 py-3 font-medium" [class.line-through]="t.status === 'DONE' || t.status === 'CANCELLED'">{{ t.title }}</td>
                <td class="whitespace-nowrap px-4 py-3">{{ t.matterReference || '-' }}</td>
                <td class="whitespace-nowrap px-4 py-3">{{ t.assigneeName }}</td>
                <td class="whitespace-nowrap px-4 py-3">@if (t.dueDate) { <span [class]="t.overdue ? 'font-medium text-danger' : ''">{{ t.dueDate | date: 'mediumDate' }}{{ t.overdue ? ' (overdue)' : '' }}</span> } @else { - }</td>
                <td class="px-4 py-3"><span [class]="prio(t.priority)">{{ pretty(t.priority) }}</span></td>
                <td class="whitespace-nowrap px-4 py-3">{{ pretty(t.status) }}</td>
                <td class="lx-actions"><lx-row-menu [actions]="actionsFor(t)" [label]="'Actions for ' + t.title" (selected)="onAction(t, $event)" /></td>
              </tr>
            } @empty { <tr><td colspan="7" class="px-4 py-10 text-center text-navy/70">No tasks here.</td></tr> }
          </tbody>
        </table>
        <lx-pager [page]="paging.page()" [size]="paging.size()" [total]="paging.total()" (pageChange)="goPage($event)" (sizeChange)="setSize($event)" />
      </div>
    </section>

    @if (creating()) {
      <lx-modal heading="New task" (closed)="creating.set(false)">
        <form [formGroup]="form" (ngSubmit)="create()" class="space-y-3" novalidate>
          <div><label class="lx-label" for="tk-title">Title</label><input id="tk-title" class="lx-input" formControlName="title" /></div>
          <div><label class="lx-label" for="tk-desc">Description</label><textarea id="tk-desc" rows="3" class="lx-input" formControlName="description"></textarea></div>
          <div class="grid gap-3 sm:grid-cols-2">
            <div><label class="lx-label" for="tk-matter">Matter (optional)</label>
              <select id="tk-matter" class="lx-input" formControlName="matterId"><option value="">None</option>
                @for (m of matters(); track m.id) { <option [value]="m.id">{{ m.reference }} - {{ m.title }}</option> }</select></div>
            <div><label class="lx-label" for="tk-asg">Assign to</label>
              <select id="tk-asg" class="lx-input" formControlName="assigneeId">
                <option [value]="me()">Me</option>
                @for (s of staff(); track s.id) { @if (s.id !== me()) { <option [value]="s.id">{{ s.fullName }}</option> } }</select></div>
            <div><label class="lx-label" for="tk-due">Due date</label><input id="tk-due" type="date" class="lx-input" formControlName="dueDate" /></div>
            <div><label class="lx-label" for="tk-pri">Priority</label>
              <select id="tk-pri" class="lx-input" formControlName="priority">@for (p of priorities; track p) { <option [value]="p">{{ pretty(p) }}</option> }</select></div>
          </div>
          @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="creating.set(false)">Cancel</button>
            <button class="lx-btn-primary" type="submit" [disabled]="busy()">Create task</button></div>
        </form>
      </lx-modal>
    }

    @if (detail(); as d) {
      <lx-modal [heading]="d.task.title" (closed)="detail.set(null)">
        <p class="flex flex-wrap items-center gap-2 text-sm"><span [class]="prio(d.task.priority)">{{ pretty(d.task.priority) }}</span>
          <span class="lx-badge-neutral">{{ pretty(d.task.status) }}</span>
          @if (d.task.matterReference) { <span class="text-navy/70">{{ d.task.matterReference }}</span> }</p>
        @if (d.task.description) { <p class="mt-3 whitespace-pre-line text-sm">{{ d.task.description }}</p> }
        <p class="mt-2 text-xs text-navy/70">Assigned to {{ d.task.assigneeName }} by {{ d.task.createdByName }}{{ d.task.dueDate ? ', due ' + (d.task.dueDate | date: 'mediumDate') : '' }}</p>
        @if (d.task.canChangeStatus) {
          <div class="mt-4 flex items-center gap-2">
            <label class="lx-label mb-0" for="tk-st">Status</label>
            <select id="tk-st" class="lx-input w-44" [value]="d.task.status" (change)="setStatus(d.task.id, $any($event.target).value)">
              @for (s of statuses; track s) { <option [value]="s">{{ pretty(s) }}</option> }</select>
          </div>
        }
        <h3 class="mt-5 text-xs font-semibold uppercase tracking-wide text-navy/70">Comments</h3>
        <ul class="mt-1 divide-y divide-navy/5 text-sm">
          @for (c of d.comments; track c.id) {
            <li class="py-2"><span class="font-medium">{{ c.authorName }}</span> <time class="text-xs text-navy/70">{{ c.createdAt | date: 'medium' }}</time><br />{{ c.body }}</li>
          } @empty { <li class="py-2 text-navy/70">No comments yet.</li> }
        </ul>
        <form [formGroup]="commentForm" (ngSubmit)="addComment(d.task.id)" class="mt-3 flex gap-2" novalidate>
          <label class="sr-only" for="tk-cm">Comment</label>
          <input id="tk-cm" class="lx-input flex-1" formControlName="body" placeholder="Add a comment" />
          <button class="lx-btn-primary" type="submit" [disabled]="busy()">Post</button>
        </form>
        @if (formError()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
      </lx-modal>
    }
  `,
})
export class TasksPage {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly scopes = SCOPES;
  protected readonly statuses = STATUSES;
  protected readonly priorities = PRIORITIES;
  protected readonly scope = signal<string>('mine');
  protected readonly overdue = signal(false);
  protected readonly priority = signal('');
  protected readonly dueFrom = signal('');
  protected readonly dueTo = signal('');
  protected readonly filtered = computed(() => !!(this.priority() || this.dueFrom() || this.dueTo()));
  protected readonly detail = signal<TaskDetail | null>(null);
  protected readonly matters = signal<MatterSummary[]>([]);
  protected readonly staff = signal<LawyerOption[]>([]);
  protected readonly creating = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly canWrite = computed(() => this.auth.hasAny(['TASK_WRITE']));
  protected readonly me = computed(() => this.auth.user()?.id ?? '');

  protected readonly form = this.fb.group({
    title: ['', [Validators.required, Validators.maxLength(200)]], description: [''], matterId: [''], assigneeId: [''],
    dueDate: [''], priority: ['NORMAL'],
  });
  protected readonly commentForm = this.fb.group({ body: ['', [Validators.required, Validators.maxLength(2000)]] });

  constructor() {
    // Come back to the same view after a reload or a shared link: the choices live in the address.
    const q = this.route.snapshot.queryParamMap;
    const scope = q.get('scope');
    if (scope && SCOPES.some((s) => s[0] === scope)) this.scope.set(scope);
    this.overdue.set(q.get('overdue') === 'true');
    const prio = q.get('priority');
    if (prio && PRIORITIES.includes(prio)) this.priority.set(prio);
    const iso = /^\d{4}-\d{2}-\d{2}$/;
    if (iso.test(q.get('dueFrom') ?? '')) this.dueFrom.set(q.get('dueFrom')!);
    if (iso.test(q.get('dueTo') ?? '')) this.dueTo.set(q.get('dueTo')!);
    const size = Number(q.get('size'));
    if ([10, 25, 50, 100].includes(size)) this.paging.setSize(size);
    const page = Number(q.get('page'));
    if (Number.isInteger(page) && page > 0) this.paging.goto(page - 1);
    this.paging.query.set(q.get('q') ?? '');
    this.load();
  }

  private persist(): void {
    const p = (v: string | null) => v || null;
    this.router.navigate([], { relativeTo: this.route, replaceUrl: true, queryParamsHandling: 'merge', queryParams: {
      scope: this.scope() === 'mine' ? null : this.scope(), overdue: this.overdue() ? 'true' : null, priority: p(this.priority()),
      dueFrom: p(this.dueFrom()), dueTo: p(this.dueTo()),
      q: p(this.paging.query().trim()), page: this.paging.wanted() > 0 ? this.paging.wanted() + 1 : null, size: this.paging.size() === 10 ? null : this.paging.size() } });
  }
  protected goPage(p: number): void { this.paging.goto(p); this.persist(); this.load(); }
  protected setSize(n: number): void { this.paging.setSize(n); this.persist(); this.load(); }

  protected prio(p: string): string { return PRIORITY_BADGE[p] ?? 'lx-badge-neutral'; }
  protected setScope(s: string): void { this.scope.set(s); this.changed(); }
  protected setOverdue(v: boolean): void { this.overdue.set(v); this.changed(); }
  protected setPriority(v: string): void { this.priority.set(v); this.changed(); }
  protected setRange(end: 'from' | 'to', v: string): void { (end === 'from' ? this.dueFrom : this.dueTo).set(v); this.changed(); }
  /** A new filter starts again from the first page. */
  private changed(): void { this.paging.goto(0); this.persist(); this.load(); }
  protected clearFilters(): void { this.priority.set(''); this.dueFrom.set(''); this.dueTo.set(''); this.changed(); }

  private loadTicket = 0;

  private load(): void {
    let q = `scope=${this.scope()}&overdue=${this.overdue()}`;
    if (this.priority()) q += `&priority=${this.priority()}`;
    if (this.dueFrom()) q += `&dueFrom=${this.dueFrom()}`;
    if (this.dueTo()) q += `&dueTo=${this.dueTo()}`;
    const ticket = ++this.loadTicket;
    this.api.get<PageResult<TaskItem>>(`/tasks/page?${q}&${this.paging.params()}`).subscribe({
      // an answer to an older request must not replace a newer one
      next: (p) => { if (ticket === this.loadTicket) { this.paging.apply(p); this.error.set(null); } },
      error: (e) => { if (ticket === this.loadTicket) this.error.set(errorMessage(e)); },
    });
  }

  protected openCreate(): void {
    this.form.reset({ title: '', description: '', matterId: '', assigneeId: this.me(), dueDate: '', priority: 'NORMAL' });
    this.formError.set(null);
    if (!this.matters().length) this.api.get<PageResponse<MatterSummary>>('/matters?size=100').subscribe({ next: (p) => this.matters.set(p.items), error: () => undefined });
    if (!this.staff().length) this.api.get<LawyerOption[]>('/matters/assignable-lawyers').subscribe({ next: (l) => this.staff.set(l), error: () => undefined });
    this.creating.set(true);
  }

  protected create(): void {
    if (this.form.invalid) { this.formError.set('A title is required.'); return; }
    const v = this.form.getRawValue();
    this.busy.set(true);
    this.api.post<TaskItem>('/tasks', {
      title: v.title, description: v.description || null, matterId: v.matterId || null, assigneeId: v.assigneeId || this.me(),
      dueDate: v.dueDate || null, priority: v.priority,
    }).subscribe({
      next: () => { this.busy.set(false); this.creating.set(false); this.load(); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }

  /** The server filters, searches and pages; typing in the search box reloads shortly after the last keystroke. */
  protected readonly paging = new ServerPaging<TaskItem>(() => { this.persist(); this.load(); });
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected actionsFor(t: TaskItem): RowAction[] {
    const list: RowAction[] = [{ id: 'view', label: 'View details', icon: 'eye' }];
    if (t.status !== 'DONE' && t.status !== 'CANCELLED') list.push({ id: 'done', label: 'Mark as done', icon: 'check' });
    return list;
  }

  protected onAction(t: TaskItem, id: string): void {
    if (id === 'view') this.view(t.id);
    if (id === 'done') {
      this.api.post<TaskItem>(`/tasks/${t.id}/status`, { status: 'DONE' }).subscribe({ next: () => this.load(), error: (e) => this.error.set(errorMessage(e)) });
    }
  }

  protected view(id: string): void {
    this.formError.set(null);
    this.commentForm.reset();
    this.api.get<TaskDetail>(`/tasks/${id}`).subscribe({ next: (d) => this.detail.set(d), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected setStatus(id: string, status: string): void {
    this.api.post<TaskItem>(`/tasks/${id}/status`, { status }).subscribe({
      next: () => { this.view(id); this.load(); },
      error: (e) => this.formError.set(errorMessage(e)),
    });
  }

  protected addComment(id: string): void {
    if (this.commentForm.invalid) return;
    this.busy.set(true);
    this.api.post(`/tasks/${id}/comments`, { body: this.commentForm.getRawValue().body }).subscribe({
      next: () => { this.busy.set(false); this.commentForm.reset(); this.view(id); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }
}

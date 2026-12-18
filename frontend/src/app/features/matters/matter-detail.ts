import { DatePipe, DecimalPipe } from '@angular/common';
import { Component, computed, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { LawyerOption, MatterDetail, Party, pretty, STATUS_BADGE, TimelineEntry } from '../../core/legal-models';
import { MatterBudget } from './matter-budget';
import { MatterChecklist } from './matter-checklist';
import { Modal } from '../../core/ui/modal';
import { RowAction, RowMenu } from '../../core/ui/row-menu';
import { DocumentsPanel } from '../documents/documents-panel';
import { ClientUpdatesPanel } from './client-updates-panel';
import { LxSelect } from '../../core/ui/lx-select';

type Tab = 'overview' | 'parties' | 'lawyers' | 'timeline' | 'client' | 'documents' | 'activity';
const NEXT: Record<string, string[]> = {
  NEW: ['UNDER_REVIEW', 'ACTIVE', 'CLOSED'], UNDER_REVIEW: ['ACTIVE', 'ON_HOLD', 'CLOSED'], ACTIVE: ['PENDING', 'ON_HOLD', 'CLOSED'],
  PENDING: ['ACTIVE', 'ON_HOLD', 'CLOSED'], ON_HOLD: ['ACTIVE', 'PENDING', 'CLOSED'], CLOSED: ['ACTIVE', 'ARCHIVED'], ARCHIVED: [],
};

@Component({
  selector: 'lx-matter-detail',
  imports: [LxSelect, RowMenu, RouterLink, DatePipe, DecimalPipe, ReactiveFormsModule, Modal, DocumentsPanel, ClientUpdatesPanel, MatterBudget, MatterChecklist],
  template: `
    <section class="mx-auto max-w-5xl">
      <a routerLink="/matters" class="text-sm text-navy/70 hover:text-navy">&larr; All matters</a>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }

      @if (m(); as d) {
        <div class="mt-3 flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 class="font-serif text-3xl font-semibold text-navy">{{ d.title }}</h1>
            <p class="mt-1 flex flex-wrap items-center gap-2 text-sm text-navy/70">{{ d.reference }}
              <a [routerLink]="['/clients', d.clientId]" class="hover:text-navy">{{ d.clientName }}</a>
              <span [class]="badge(d.status)">{{ pretty(d.status) }}</span><span class="lx-badge-neutral">{{ pretty(d.priority) }} priority</span></p>
          </div>
          @if (d.access.canWrite && next(d.status).length) { <button class="lx-btn-primary" type="button" (click)="openStatus()">Change status</button> }
        </div>
        @if (!d.access.canWrite) { <p class="mt-3 rounded-lg bg-soft p-3 text-sm text-navy/70">You have read-only access to this matter.</p> }

        <nav class="mt-6 flex flex-wrap gap-1 border-b border-navy/10" role="tablist" aria-label="Matter sections">
          @for (t of tabs; track t.key) {
            <button type="button" role="tab" [attr.aria-selected]="tab() === t.key" (click)="select(t.key)"
                    class="-mb-px border-b-2 px-3 py-2 text-sm font-medium"
                    [class]="tab() === t.key ? 'border-gold text-navy' : 'border-transparent text-navy/70 hover:text-navy'">{{ t.label }}</button>
          }
        </nav>

        <div class="mt-4" role="tabpanel">
          @switch (tab()) {
            @case ('overview') {
              <div class="lx-card"><dl class="grid grid-cols-[9rem_1fr] gap-y-2 text-sm">
                <dt class="text-navy/70">Category</dt><dd>{{ d.category?.name || '-' }}</dd>
                <dt class="text-navy/70">Department</dt><dd>{{ d.department?.name || '-' }}</dd>
                <dt class="text-navy/70">Court</dt><dd>{{ d.court || '-' }}</dd>
                <dt class="text-navy/70">Jurisdiction</dt><dd>{{ d.jurisdiction || '-' }}</dd>
                <dt class="text-navy/70">Case number</dt><dd>{{ d.caseNumber || '-' }}</dd>
                <dt class="text-navy/70">Opened</dt><dd>{{ d.openedOn }}</dd>
                @if (d.closedOn) { <dt class="text-navy/70">Closed</dt><dd>{{ d.closedOn }} - {{ d.closureReason }}</dd> }
                <dt class="text-navy/70">Conflict check</dt><dd>{{ d.conflictCheck ? d.conflictCheck.reference + ' (' + pretty(d.conflictCheck.decision || 'no matches') + ')' : 'Not linked' }}</dd>
              </dl>
              @if (d.description) { <p class="mt-4 whitespace-pre-line border-t border-navy/10 pt-3 text-sm">{{ d.description }}</p> }</div>
              @if (canApplyChecklist() && d.access.canWrite) { <lx-matter-checklist [matterId]="d.id" /> }
              @if (canSeeBudget()) { <lx-matter-budget [matterId]="d.id" [canEdit]="d.access.canWrite" /> }
            }
            @case ('parties') {
              <div class="lx-card">
                <ul class="divide-y divide-navy/5 text-sm">
                  @for (p of d.parties; track p.id) {
                    <li class="flex items-center justify-between py-2"><span><span class="font-medium">{{ p.name }}</span> <span class="lx-badge-neutral">{{ pretty(p.type) }}</span>
                      <span class="block text-xs text-navy/70">{{ p.description }} {{ p.email }} {{ p.phone }}</span></span>
                      @if (d.access.canWrite) { <lx-row-menu [actions]="partyActions" [label]="'Actions for ' + p.name" (selected)="removeParty(p)" /> }</li>
                  } @empty { <li class="py-4 text-navy/70">No parties recorded.</li> }
                </ul>
                @if (d.access.canWrite) {
                  <form [formGroup]="partyForm" (ngSubmit)="addParty()" class="mt-4 grid gap-2 border-t border-navy/10 pt-4 sm:grid-cols-[1fr_1fr_auto]" novalidate>
                    <input class="lx-input" formControlName="name" placeholder="Name" aria-label="Party name" />
                    <select class="lx-input" formControlName="type" aria-label="Party type"><option value="OPPOSING_PARTY">Opposing party</option><option value="OPPOSING_COUNSEL">Opposing counsel</option>
                      <option value="WITNESS">Witness</option><option value="RELATED_ORGANIZATION">Related organisation</option><option value="OTHER">Other</option></select>
                    <button class="lx-btn-primary" type="submit">Add</button>
                  </form>
                }
              </div>
            }
            @case ('lawyers') {
              <div class="lx-card">
                <ul class="divide-y divide-navy/5 text-sm">
                  @for (l of d.lawyers; track l.userId) { <li class="py-2"><span class="font-medium">{{ l.fullName }}</span> <span [class]="l.role === 'LEAD' ? 'lx-badge-ok' : 'lx-badge-neutral'">{{ pretty(l.role) }}</span></li> }
                </ul>
                @if (d.access.canAssign) { <button class="lx-btn-ghost mt-4" type="button" (click)="openLawyers()">Change lawyers</button> }
                <p class="mt-3 text-xs text-navy/70">Assigned lawyers are the only users (besides firm-wide readers) who can open this matter.</p>
              </div>
            }
            @case ('timeline') {
              <div class="lx-card">
                @if (d.access.canWrite) {
                  <form [formGroup]="eventForm" (ngSubmit)="addEvent()" class="mb-4 space-y-2 border-b border-navy/10 pb-4" novalidate>
                    <div class="grid gap-2 sm:grid-cols-[10rem_1fr]">
                      <select class="lx-input" formControlName="type" aria-label="Entry type"><option value="NOTE">Note</option><option value="PROCEEDING">Proceeding</option>
                        <option value="FILING">Filing</option><option value="MILESTONE">Milestone</option><option value="OUTCOME">Outcome</option></select>
                      <input class="lx-input" formControlName="title" placeholder="Title" aria-label="Entry title" />
                    </div>
                    <textarea class="lx-input" rows="2" formControlName="body" placeholder="Details" aria-label="Entry details"></textarea>
                    <div class="flex items-center justify-between">
                      @if (canNotes()) { <label class="flex items-center gap-2 text-sm"><input type="checkbox" formControlName="privileged" />Privileged (only users with legal-notes access)</label> }
                      @else { <span class="text-xs text-navy/70">Entries are visible to everyone on the matter.</span> }
                      <button class="lx-btn-primary" type="submit">Add entry</button>
                    </div>
                  </form>
                }
                <div class="mb-3 flex flex-wrap gap-2" role="group" aria-label="Filter the timeline">
                  @for (f of timelineFilters; track f.key) {
                    <button type="button" class="rounded-full border px-3 py-1 text-xs" [class]="timelineFilter() === f.key ? 'border-navy bg-navy text-white' : 'border-navy/20 text-navy'" [attr.aria-pressed]="timelineFilter() === f.key" (click)="timelineFilter.set(f.key)">{{ f.label }}</button>
                  }
                </div>
                <ul class="space-y-3 text-sm">
                  @for (t of shownTimeline(); track t.kind + t.type + t.id) {
                    <li class="border-l-2 pl-3" [class]="t.privileged ? 'border-gold' : 'border-navy/15'">
                      <p class="font-medium">{{ t.title }} @if (t.privileged) { <span class="lx-badge-bad">Privileged</span> } @if (upcoming(t)) { <span class="lx-badge-ok">Upcoming</span> }</p>
                      @if (t.body) { <p class="whitespace-pre-line text-navy/80">{{ t.body }}</p> }
                      <p class="text-xs text-navy/70">{{ pretty(t.type) }} - {{ t.actor || 'system' }} - {{ t.at | date: 'medium' }}</p>
                    </li>
                  } @empty { <li class="text-navy/70">Nothing on the timeline yet.</li> }
                </ul>
                @if (!d.access.canViewPrivileged) { <p class="mt-3 text-xs text-navy/70">Privileged entries are hidden from your role.</p> }
              </div>
            }
            @case ('client') { <lx-client-updates-panel [matterId]="d.id" [canWrite]="d.access.canWrite" /> }
            @case ('documents') { <lx-documents-panel [matterId]="d.id" /> }
            @case ('activity') {
              <div class="lx-card"><ul class="divide-y divide-navy/5 text-sm">
                @for (a of activity(); track a.occurredAt + a.action) {
                  <li class="flex justify-between py-2"><span>{{ pretty(a.action) }} <span class="text-navy/70">by {{ a.actorEmail || 'system' }}</span></span>
                    <time class="text-xs text-navy/70">{{ a.occurredAt | date: 'medium' }}</time></li>
                } @empty { <li class="py-4 text-navy/70">No activity recorded.</li> }</ul></div>
            }
          }
        </div>

        @if (statusOpen()) {
          <lx-modal heading="Change status" (closed)="statusOpen.set(false)">
            <form [formGroup]="statusForm" (ngSubmit)="changeStatus()" class="space-y-3" novalidate>
              <div><label class="lx-label" for="st-s">New status</label>
                <select id="st-s" class="lx-input" formControlName="status" (change)="loadClosing($any($event.target).value)">@for (s of next(d.status); track s) { <option [value]="s">{{ pretty(s) }}</option> }</select></div>
              @if (closing().length) {
                <div class="rounded-lg border border-gold/50 bg-gold/10 p-3 text-sm" role="group" aria-label="Still open on this matter">
                  <p class="font-medium">Still open on this matter</p>
                  <ul class="mt-1 list-disc pl-5">@for (i of closing(); track i.code) { <li>{{ i.label }}: {{ i.amount ? (i.amount | number) : i.count }}</li> }</ul>
                  <label class="mt-2 flex items-start gap-2"><input type="checkbox" id="st-ack" [checked]="acknowledged()" (change)="acknowledged.set($any($event.target).checked)" /><span>I have seen these and want to close the matter anyway.</span></label>
                </div>
              }
              <div><label class="lx-label" for="st-r">Reason (required to close, archive or reopen)</label><textarea id="st-r" class="lx-input" rows="3" formControlName="reason"></textarea></div>
              @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
              <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="statusOpen.set(false)">Cancel</button><button class="lx-btn-primary" type="submit">Save</button></div>
            </form>
          </lx-modal>
        }
        @if (lawyersOpen()) {
          <lx-modal heading="Change lawyers" (closed)="lawyersOpen.set(false)">
            <label class="lx-label" for="lw-lead">Lead lawyer</label>
            <select id="lw-lead" class="lx-input" [value]="lead()" (change)="lead.set($any($event.target).value)">@for (l of leads(); track l.id) { <option [value]="l.id">{{ l.fullName }}</option> }</select>
            <p class="lx-label mt-3">Supporting lawyers</p>
            <div class="max-h-40 space-y-1 overflow-y-auto">@for (l of lawyers(); track l.id) {
              <label class="flex items-center gap-2 text-sm"><input type="checkbox" [checked]="support().has(l.id)" [disabled]="l.id === lead()" (change)="toggleSupport(l.id)" />{{ l.fullName }}</label> }</div>
            <label class="mt-3 flex items-center gap-2 text-sm"><input id="lw-move" type="checkbox" [checked]="moveTasks()" (change)="moveTasks.set($any($event.target).checked)" />Move open tasks of removed lawyers to the lead lawyer</label>
            @if (formError()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
            <div class="mt-4 flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="lawyersOpen.set(false)">Cancel</button><button class="lx-btn-primary" type="button" (click)="saveLawyers()">Save</button></div>
          </lx-modal>
        }
      } @else if (!error()) { <div class="lx-card mt-6 h-40 animate-pulse"></div> }
    </section>
  `,
})
export class MatterDetailPage {
  readonly id = input.required<string>();
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly tabs: { key: Tab; label: string }[] = [
    { key: 'overview', label: 'Overview' }, { key: 'parties', label: 'Parties' }, { key: 'lawyers', label: 'Lawyers' },
    { key: 'timeline', label: 'Timeline' }, { key: 'client', label: 'Client updates' }, { key: 'documents', label: 'Documents' }, { key: 'activity', label: 'Activity' },
  ];
  protected readonly tab = signal<Tab>('overview');
  protected readonly m = signal<MatterDetail | null>(null);
  protected readonly timeline = signal<TimelineEntry[]>([]);
  /** Which kinds of entry the timeline shows: everything, or one group. */
  protected readonly timelineFilters = [
    { key: 'ALL', label: 'Everything' }, { key: 'NOTES', label: 'Notes and status' }, { key: 'DATES', label: 'Hearings and dates' },
    { key: 'TASKS', label: 'Tasks' }, { key: 'DOCS', label: 'Documents' }, { key: 'TEAM', label: 'Team' },
  ];
  protected readonly timelineFilter = signal('ALL');
  protected readonly shownTimeline = computed(() => {
    const group: Record<string, string[]> = { NOTES: ['EVENT', 'STATUS'], DATES: ['CALENDAR'], TASKS: ['TASK'], DOCS: ['DOCUMENT'], TEAM: ['ASSIGNMENT'] };
    const f = this.timelineFilter();
    return f === 'ALL' ? this.timeline() : this.timeline().filter((t) => (group[f] ?? []).includes(t.kind));
  });
  protected upcoming(t: TimelineEntry): boolean { return t.kind === 'CALENDAR' && new Date(t.at).getTime() > Date.now(); }
  protected readonly activity = signal<{ action: string; actorEmail?: string; occurredAt: string }[]>([]);
  protected readonly lawyers = signal<LawyerOption[]>([]);
  protected readonly lead = signal('');
  protected readonly support = signal<Set<string>>(new Set());
  protected readonly leads = computed(() => this.lawyers().filter((l) => l.canLead));
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly statusOpen = signal(false);
  protected readonly closing = signal<{ code: string; label: string; count: number; amount: number }[]>([]);
  protected readonly acknowledged = signal(false);
  protected readonly lawyersOpen = signal(false);
  protected readonly moveTasks = signal(true);
  protected readonly canApplyChecklist = computed(() => this.auth.hasAny(['TASK_WRITE']));
  protected readonly canSeeBudget = computed(() => this.auth.hasAny(['MATTER_WRITE', 'BILLING_READ']));
  protected readonly canNotes = computed(() => this.auth.hasAny(['LEGAL_NOTES_WRITE']));

  protected readonly partyForm = this.fb.group({ name: ['', Validators.required], type: ['OPPOSING_PARTY'] });
  protected readonly eventForm = this.fb.group({ type: ['NOTE'], title: ['', Validators.required], body: [''], privileged: [true] });
  protected readonly statusForm = this.fb.group({ status: [''], reason: [''] });

  ngOnInit(): void { this.reload(); }
  protected badge(s: string): string { return STATUS_BADGE[s] ?? 'lx-badge-neutral'; }
  protected next(s: string): string[] { return NEXT[s] ?? []; }

  private reload(): void {
    this.api.get<MatterDetail>(`/matters/${this.id()}`).subscribe({ next: (d) => this.m.set(d), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected select(t: Tab): void {
    this.tab.set(t);
    this.formError.set(null);
    if (t === 'timeline') this.api.get<TimelineEntry[]>(`/matters/${this.id()}/timeline`).subscribe({ next: (x) => this.timeline.set(x), error: (e) => this.error.set(errorMessage(e)) });
    if (t === 'activity') this.api.get<{ action: string; actorEmail?: string; occurredAt: string }[]>(`/matters/${this.id()}/activity`).subscribe({ next: (x) => this.activity.set(x), error: (e) => this.error.set(errorMessage(e)) });
  }

  private flash(msg: string): void { this.notice.set(msg); this.error.set(null); setTimeout(() => this.notice.set(null), 4000); }

  protected openStatus(): void {
    const first = this.next(this.m()!.status)[0];
    this.statusForm.reset({ status: first, reason: '' });
    this.formError.set(null);
    this.statusOpen.set(true);
    this.loadClosing(first);
  }
  protected loadClosing(status: string): void {
    this.closing.set([]);
    this.acknowledged.set(false);
    if (status !== 'CLOSED') return;
    this.api.get<{ items: { code: string; label: string; count: number; amount: number }[] }>(`/matters/${this.id()}/closing-check`).subscribe({
      next: (r) => this.closing.set(r.items), error: () => this.closing.set([]),
    });
  }
  protected changeStatus(): void {
    const v = this.statusForm.getRawValue();
    if (v.status === 'CLOSED' && this.closing().length && !this.acknowledged()) { this.formError.set('Tick the box to confirm you have seen what is still open.'); return; }
    this.api.post<MatterDetail>(`/matters/${this.id()}/status`, { status: v.status, reason: v.reason || null, acknowledgeOpenItems: this.acknowledged() }).subscribe({
      next: (d) => { this.m.set(d); this.statusOpen.set(false); this.flash('Status updated.'); }, error: (e) => this.formError.set(errorMessage(e)),
    });
  }

  protected addParty(): void {
    if (this.partyForm.invalid) return;
    this.api.post<Party>(`/matters/${this.id()}/parties`, this.partyForm.getRawValue()).subscribe({
      next: () => { this.partyForm.reset({ name: '', type: 'OPPOSING_PARTY' }); this.reload(); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }
  protected readonly partyActions: RowAction[] = [{ id: 'remove', label: 'Remove party', icon: 'trash', danger: true }];

  protected removeParty(p: Party): void {
    this.api.delete(`/matters/${this.id()}/parties/${p.id}`).subscribe({ next: () => this.reload(), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected addEvent(): void {
    if (this.eventForm.invalid) return;
    const v = this.eventForm.getRawValue();
    this.api.post<TimelineEntry>(`/matters/${this.id()}/events`, { ...v, body: v.body || null, privileged: this.canNotes() ? v.privileged : false }).subscribe({
      next: () => { this.eventForm.reset({ type: 'NOTE', title: '', body: '', privileged: true }); this.select('timeline'); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected openLawyers(): void {
    const d = this.m()!;
    this.lead.set(d.lawyers.find((l) => l.role === 'LEAD')?.userId ?? '');
    this.support.set(new Set(d.lawyers.filter((l) => l.role === 'SUPPORTING').map((l) => l.userId)));
    this.formError.set(null);
    this.api.get<LawyerOption[]>('/matters/assignable-lawyers').subscribe({ next: (l) => { this.lawyers.set(l); this.lawyersOpen.set(true); }, error: (e) => this.error.set(errorMessage(e)) });
  }
  protected toggleSupport(id: string): void {
    const s = new Set(this.support());
    if (s.has(id)) s.delete(id); else s.add(id);
    this.support.set(s);
  }
  protected saveLawyers(): void {
    this.api.put<MatterDetail>(`/matters/${this.id()}/lawyers`, { leadUserId: this.lead(), supportingUserIds: [...this.support()].filter((x) => x !== this.lead()), moveOpenTasks: this.moveTasks() }).subscribe({
      next: (d) => { this.m.set(d); this.lawyersOpen.set(false); this.flash('Lawyers updated.'); }, error: (e) => this.formError.set(errorMessage(e)),
    });
  }
}

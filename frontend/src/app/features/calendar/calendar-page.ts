import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { CalendarEvent, EVENT_TYPES, LawyerOption, MatterSummary, fromLocalInput, pretty, toLocalInput } from '../../core/legal-models';
import { PageResponse } from '../../core/models';
import { Modal } from '../../core/ui/modal';
import { LxSelect } from '../../core/ui/lx-select';

const TYPE_BADGE: Record<string, string> = { HEARING: 'lx-badge-bad', DEADLINE: 'lx-badge-warn', APPOINTMENT: 'lx-badge-neutral', MEETING: 'lx-badge-neutral' };

@Component({
  selector: 'lx-calendar',
  imports: [LxSelect, ReactiveFormsModule, DatePipe, Modal],
  template: `
    <section class="mx-auto max-w-5xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Calendar</h1>
          <p class="text-navy/60">Appointments, hearings, deadlines and meetings you are involved in or may see through your matters.</p></div>
        @if (canWrite()) { <button class="lx-btn-primary" type="button" (click)="openCreate()">New event</button> }
      </div>

      <div class="mt-5 flex flex-wrap items-center gap-2">
        <button class="lx-btn-ghost" type="button" (click)="shift(-1)" aria-label="Previous month">&larr;</button>
        <h2 class="min-w-40 text-center font-medium text-navy" aria-live="polite">{{ monthStart() | date: 'MMMM yyyy' }}</h2>
        <button class="lx-btn-ghost" type="button" (click)="shift(1)" aria-label="Next month">&rarr;</button>
        <button class="lx-btn-ghost" type="button" (click)="today()">Today</button>
        <label class="sr-only" for="cal-type">Type</label>
        <select id="cal-type" class="lx-input ml-auto w-44" [value]="type()" (change)="setType($any($event.target).value)">
          <option value="">All types</option>@for (t of types; track t) { <option [value]="t">{{ pretty(t) }}</option> }
        </select>
      </div>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <div class="mt-4 space-y-4">
        @for (g of days(); track g.day) {
          <div class="lx-card p-0">
            <h3 class="border-b border-navy/10 bg-soft px-4 py-2 text-sm font-semibold text-navy">{{ g.day | date: 'EEEE, d MMMM' }}</h3>
            <ul class="divide-y divide-navy/5">
              @for (e of g.events; track e.id) {
                <li>
                  <button type="button" class="flex w-full items-start gap-3 px-4 py-3 text-left hover:bg-soft/60" (click)="view(e)">
                    <time class="w-14 shrink-0 text-sm font-medium text-navy" [attr.datetime]="e.startsAt">{{ e.startsAt | date: 'HH:mm' }}</time>
                    <span class="min-w-0 flex-1">
                      <span class="block truncate font-medium" [class.line-through]="e.status === 'CANCELLED'">{{ e.title }}</span>
                      <span class="block text-xs text-navy/60">{{ e.matterReference }} {{ e.location || e.court || '' }}</span>
                    </span>
                    <span [class]="badge(e.eventType)">{{ pretty(e.eventType) }}</span>
                    @if (e.status !== 'SCHEDULED') { <span class="lx-badge-neutral">{{ pretty(e.status) }}</span> }
                  </button>
                </li>
              }
            </ul>
          </div>
        } @empty { <p class="lx-card py-10 text-center text-navy/60">Nothing scheduled this month.</p> }
      </div>
    </section>

    @if (creating()) {
      <lx-modal heading="New calendar event" (closed)="creating.set(false)">
        <form [formGroup]="form" (ngSubmit)="create()" class="space-y-3" novalidate>
          <div class="grid gap-3 sm:grid-cols-2">
            <div><label class="lx-label" for="ev-type">Type</label>
              <select id="ev-type" class="lx-input" formControlName="eventType">@for (t of types; track t) { <option [value]="t">{{ pretty(t) }}</option> }</select></div>
            <div><label class="lx-label" for="ev-matter">Matter {{ needsMatter() ? '(required)' : '(optional)' }}</label>
              <select id="ev-matter" class="lx-input" formControlName="matterId"><option value="">None</option>
                @for (m of matters(); track m.id) { <option [value]="m.id">{{ m.reference }} - {{ m.title }}</option> }</select></div>
          </div>
          <div><label class="lx-label" for="ev-title">Title</label><input id="ev-title" class="lx-input" formControlName="title" />
            <p class="mt-1 text-xs text-navy/50">Titles may be visible to attendees; avoid sensitive detail.</p></div>
          <div class="grid gap-3 sm:grid-cols-2">
            <div><label class="lx-label" for="ev-start">Starts</label><input id="ev-start" type="datetime-local" class="lx-input" formControlName="startsAt" /></div>
            <div><label class="lx-label" for="ev-end">Ends (optional)</label><input id="ev-end" type="datetime-local" class="lx-input" formControlName="endsAt" /></div>
          </div>
          <div class="grid gap-3 sm:grid-cols-2">
            <div><label class="lx-label" for="ev-loc">Location</label><input id="ev-loc" class="lx-input" formControlName="location" /></div>
            <div><label class="lx-label" for="ev-court">Court (hearings)</label><input id="ev-court" class="lx-input" formControlName="court" /></div>
          </div>
          @if (staff().length) {
            <fieldset><legend class="lx-label">Attendees</legend>
              <div class="grid max-h-36 gap-1 overflow-y-auto rounded-lg border border-navy/10 p-2 sm:grid-cols-2">
                @for (s of staff(); track s.id) {
                  <label class="flex items-center gap-2 text-sm"><input type="checkbox" [checked]="picked().has(s.id)" (change)="toggle(s.id)" /> {{ s.fullName }}</label>
                }
              </div></fieldset>
          }
          @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="creating.set(false)">Cancel</button>
            <button class="lx-btn-primary" type="submit" [disabled]="busy()">Save event</button></div>
        </form>
      </lx-modal>
    }

    @if (selected(); as e) {
      <lx-modal [heading]="e.title" (closed)="close()">
        <p class="flex flex-wrap items-center gap-2 text-sm"><span [class]="badge(e.eventType)">{{ pretty(e.eventType) }}</span>
          <span class="lx-badge-neutral">{{ pretty(e.status) }}</span>
          @if (e.rescheduleCount) { <span class="text-navy/60">Rescheduled {{ e.rescheduleCount }}x</span> }</p>
        <dl class="mt-3 grid grid-cols-[7rem_1fr] gap-y-2 text-sm">
          <dt class="text-navy/60">When</dt><dd>{{ e.startsAt | date: 'EEE d MMM y, HH:mm' }}{{ e.endsAt ? ' to ' + (e.endsAt | date: 'HH:mm') : '' }}</dd>
          @if (e.matterReference) { <dt class="text-navy/60">Matter</dt><dd>{{ e.matterReference }}</dd> }
          @if (e.court) { <dt class="text-navy/60">Court</dt><dd>{{ e.court }}</dd> }
          @if (e.location) { <dt class="text-navy/60">Location</dt><dd>{{ e.location }}</dd> }
          @if (e.description) { <dt class="text-navy/60">Notes</dt><dd>{{ e.description }}</dd> }
          @if (e.attendees.length) { <dt class="text-navy/60">Attendees</dt><dd>{{ names(e) }}</dd> }
          @if (e.statusReason) { <dt class="text-navy/60">Reason</dt><dd>{{ e.statusReason }}</dd> }
        </dl>
        @if (e.canEdit) {
          <form [formGroup]="actionForm" class="mt-5 space-y-3 border-t border-navy/10 pt-4" novalidate>
            <div class="grid gap-3 sm:grid-cols-2">
              <div><label class="lx-label" for="ac-start">New start (to reschedule)</label><input id="ac-start" type="datetime-local" class="lx-input" formControlName="startsAt" /></div>
              <div><label class="lx-label" for="ac-reason">Reason (required to reschedule or cancel)</label><input id="ac-reason" class="lx-input" formControlName="reason" /></div>
            </div>
            @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
            <div class="flex flex-wrap justify-end gap-2">
              <button class="lx-btn-ghost" type="button" [disabled]="busy()" (click)="complete(e)">Mark completed</button>
              <button class="lx-btn-ghost" type="button" [disabled]="busy()" (click)="reschedule(e)">Reschedule</button>
              <button class="lx-btn-ghost text-danger" type="button" [disabled]="busy()" (click)="cancel(e)">Cancel event</button>
            </div>
          </form>
        }
      </lx-modal>
    }
  `,
})
export class CalendarPage {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly types = EVENT_TYPES;
  protected readonly monthStart = signal(this.firstOfMonth(new Date()));
  protected readonly type = signal('');
  protected readonly events = signal<CalendarEvent[]>([]);
  protected readonly matters = signal<MatterSummary[]>([]);
  protected readonly staff = signal<LawyerOption[]>([]);
  protected readonly picked = signal<Set<string>>(new Set());
  protected readonly selected = signal<CalendarEvent | null>(null);
  protected readonly creating = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly canWrite = computed(() => this.auth.hasAny(['CALENDAR_WRITE']));

  protected readonly form = this.fb.group({
    eventType: ['APPOINTMENT'], matterId: [''], title: ['', [Validators.required, Validators.maxLength(200)]],
    startsAt: ['', Validators.required], endsAt: [''], location: [''], court: [''],
  });
  protected readonly actionForm = this.fb.group({ startsAt: [''], reason: [''] });
  protected readonly needsMatter = computed(() => this.typeValue() === 'HEARING' || this.typeValue() === 'DEADLINE');
  private readonly typeValue = signal('APPOINTMENT');

  /** Events grouped by local calendar day. */
  protected readonly days = computed(() => {
    const groups = new Map<string, CalendarEvent[]>();
    for (const e of this.events()) {
      const day = this.localDay(e.startsAt);
      groups.set(day, [...(groups.get(day) ?? []), e]);
    }
    return [...groups.entries()].map(([day, events]) => ({ day, events }));
  });

  constructor() {
    this.form.controls.eventType.valueChanges.subscribe((v) => this.typeValue.set(v));
    this.load();
  }

  private firstOfMonth(d: Date): Date { return new Date(d.getFullYear(), d.getMonth(), 1); }
  private localDay(iso: string): string {
    const d = new Date(iso);
    return `${d.getFullYear()}-${String(d.getMonth() + 1).padStart(2, '0')}-${String(d.getDate()).padStart(2, '0')}T12:00:00`;
  }
  protected badge(t: string): string { return TYPE_BADGE[t] ?? 'lx-badge-neutral'; }
  protected names(e: CalendarEvent): string { return e.attendees.map((a) => a.name).join(', '); }

  protected shift(months: number): void {
    const d = this.monthStart();
    this.monthStart.set(new Date(d.getFullYear(), d.getMonth() + months, 1));
    this.load();
  }
  protected today(): void { this.monthStart.set(this.firstOfMonth(new Date())); this.load(); }
  protected setType(t: string): void { this.type.set(t); this.load(); }

  private load(): void {
    const from = this.monthStart();
    const to = new Date(from.getFullYear(), from.getMonth() + 1, 1);
    const q = `from=${encodeURIComponent(from.toISOString())}&to=${encodeURIComponent(to.toISOString())}${this.type() ? '&type=' + this.type() : ''}`;
    this.api.get<CalendarEvent[]>(`/calendar/events?${q}`).subscribe({
      next: (e) => { this.events.set(e); this.error.set(null); },
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected openCreate(): void {
    this.form.reset({ eventType: 'APPOINTMENT', matterId: '', title: '', startsAt: '', endsAt: '', location: '', court: '' });
    this.picked.set(new Set());
    this.formError.set(null);
    if (!this.matters().length) {
      this.api.get<PageResponse<MatterSummary>>('/matters?size=100').subscribe({ next: (p) => this.matters.set(p.items), error: () => undefined });
    }
    // Staff picker uses the matter staffing list; roles without it can still schedule without attendees.
    if (!this.staff().length) this.api.get<LawyerOption[]>('/matters/assignable-lawyers').subscribe({ next: (l) => this.staff.set(l), error: () => undefined });
    this.creating.set(true);
  }
  protected toggle(id: string): void {
    const s = new Set(this.picked());
    if (s.has(id)) s.delete(id); else s.add(id);
    this.picked.set(s);
  }

  protected create(): void {
    const v = this.form.getRawValue();
    if (this.form.invalid) { this.formError.set('A title and a start time are required.'); return; }
    if (this.needsMatter() && !v.matterId) { this.formError.set('Hearings and deadlines must belong to a matter.'); return; }
    this.busy.set(true);
    this.api.post<CalendarEvent>('/calendar/events', {
      eventType: v.eventType, title: v.title, matterId: v.matterId || null, startsAt: fromLocalInput(v.startsAt),
      endsAt: fromLocalInput(v.endsAt), location: v.location || null, court: v.court || null, attendeeIds: [...this.picked()],
    }).subscribe({
      next: () => { this.busy.set(false); this.creating.set(false); this.load(); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }

  protected view(e: CalendarEvent): void {
    this.formError.set(null);
    this.actionForm.reset({ startsAt: toLocalInput(e.startsAt), reason: '' });
    this.selected.set(e);
  }
  protected close(): void { this.selected.set(null); }

  private act(path: string, body?: unknown): void {
    this.busy.set(true);
    this.api.post<CalendarEvent>(path, body).subscribe({
      next: () => { this.busy.set(false); this.selected.set(null); this.load(); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }
  protected complete(e: CalendarEvent): void { this.act(`/calendar/events/${e.id}/complete`); }
  protected cancel(e: CalendarEvent): void {
    const reason = this.actionForm.getRawValue().reason.trim();
    if (!reason) { this.formError.set('Give a reason for cancelling.'); return; }
    this.act(`/calendar/events/${e.id}/cancel`, { reason });
  }
  protected reschedule(e: CalendarEvent): void {
    const v = this.actionForm.getRawValue();
    if (!v.reason.trim() || !v.startsAt) { this.formError.set('Choose a new start and give a reason.'); return; }
    this.act(`/calendar/events/${e.id}/reschedule`, { startsAt: fromLocalInput(v.startsAt), reason: v.reason.trim() });
  }
}

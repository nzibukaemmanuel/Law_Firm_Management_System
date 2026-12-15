import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { GeneratedReport, ReportSchedule } from '../../core/legal-models';
import { ClientPaging } from '../../core/ui/client-paging';
import { TableSearch } from '../../core/ui/table-search';

const DAYS = ['Monday', 'Tuesday', 'Wednesday', 'Thursday', 'Friday', 'Saturday', 'Sunday'];
const KINDS: Record<string, string> = { operations: 'Operations', finance: 'Finance', staff: 'Staff' };

/**
 * Reports produced automatically at 06:00 (firm time) every week or month. Files are kept here, not emailed; the latest
 * twelve of each schedule are kept.
 */
@Component({
  selector: 'lx-scheduled-reports',
  imports: [ReactiveFormsModule, DatePipe, RouterLink, TableSearch],
  template: `
    <section class="mx-auto max-w-7xl">
      <a routerLink="/reports" class="text-sm font-medium text-slate hover:underline">&larr; Reports</a>
      <h1 class="mt-1 font-serif text-3xl font-semibold text-navy">Scheduled reports</h1>
      <p class="text-navy/70">A report is produced at 06:00 on the day you choose and kept here for download. Nothing is emailed. The latest 12 files of each schedule are kept.</p>
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <form class="lx-card mt-5 grid gap-3 sm:grid-cols-6" [formGroup]="form" (ngSubmit)="create()" novalidate>
        <div class="sm:col-span-2"><label class="lx-label" for="sr-n">Name</label><input id="sr-n" class="lx-input" maxlength="100" formControlName="name" /></div>
        <div><label class="lx-label" for="sr-k">Report</label>
          <select id="sr-k" class="lx-input" formControlName="kind"><option value="operations">Operations</option><option value="finance">Finance</option><option value="staff">Staff</option></select></div>
        <div><label class="lx-label" for="sr-f">File type</label>
          <select id="sr-f" class="lx-input" formControlName="format"><option value="xlsx">Excel</option><option value="pdf">PDF</option><option value="csv">CSV</option></select></div>
        <div><label class="lx-label" for="sr-q">Repeats</label>
          <select id="sr-q" class="lx-input" formControlName="frequency"><option value="WEEKLY">Weekly</option><option value="MONTHLY">Monthly</option></select></div>
        <div>
          @if (form.controls.frequency.value === 'WEEKLY') {
            <label class="lx-label" for="sr-d">On</label>
            <select id="sr-d" class="lx-input" formControlName="dayOfWeek">@for (d of days; track $index) { <option [value]="$index + 1">{{ d }}</option> }</select>
          } @else {
            <label class="lx-label" for="sr-m">Day of month</label>
            <input id="sr-m" class="lx-input" type="number" min="1" max="28" formControlName="dayOfMonth" />
          }
        </div>
        <div class="sm:col-span-6 flex justify-end"><button class="lx-btn-primary" type="submit" [disabled]="busy()">Add schedule</button></div>
      </form>

      <h2 class="mt-8 font-serif text-xl font-semibold text-navy">Schedules</h2>
      <lx-table-search class="mt-3" [paging]="schedulePaging" />
      <div class="lx-card overflow-x-auto p-0">
        <table class="lx-table">
          <thead><tr><th class="px-4 py-3">Name</th><th class="px-4 py-3">When</th><th class="px-4 py-3">Next run</th><th class="px-4 py-3">Last run</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr></thead>
          <tbody>
            @for (s of schedulePaging.filtered(); track s.id) {
              <tr class="border-t border-navy/10">
                <td class="px-4 py-3"><span class="font-medium">{{ s.name }}</span><span class="block text-xs text-navy/70">{{ kindLabel(s.kind) }} - {{ s.format.toUpperCase() }} - {{ s.createdBy }}</span></td>
                <td class="px-4 py-3">{{ when(s) }}</td>
                <td class="px-4 py-3">@if (s.active) { {{ s.nextRunAt | date: 'medium' }} } @else { <span class="lx-badge-neutral">Paused</span> }</td>
                <td class="px-4 py-3">@if (s.lastRunAt) { {{ s.lastRunAt | date: 'medium' }} } @else { Never }
                  @if (s.lastError) { <span class="block text-xs text-danger">{{ s.lastError }}</span> }</td>
                <td class="px-4 py-3 text-right whitespace-nowrap">
                  @if (s.canManage) {
                    <button class="lx-btn-ghost" type="button" (click)="run(s)" [attr.aria-label]="'Run ' + s.name + ' now'">Run now</button>
                    <button class="lx-btn-ghost" type="button" (click)="toggle(s)">{{ s.active ? 'Pause' : 'Resume' }}</button>
                    <button class="lx-btn-ghost text-danger" type="button" (click)="remove(s)" [attr.aria-label]="'Delete ' + s.name">Delete</button>
                  }
                </td>
              </tr>
            } @empty { <tr><td colspan="5" class="px-4 py-10 text-center text-navy/70">No schedules yet.</td></tr> }
          </tbody>
        </table>
      </div>

      <h2 class="mt-8 font-serif text-xl font-semibold text-navy">Produced files</h2>
      <lx-table-search class="mt-3" [paging]="filePaging" />
      <div class="lx-card overflow-x-auto p-0">
        <table class="lx-table">
          <thead><tr><th class="px-4 py-3">File</th><th class="px-4 py-3">Schedule</th><th class="px-4 py-3">Produced</th><th class="px-4 py-3"><span class="sr-only">Download</span></th></tr></thead>
          <tbody>
            @for (f of filePaging.filtered(); track f.id) {
              <tr class="border-t border-navy/10">
                <td class="px-4 py-3 font-medium">{{ f.filename }}<span class="block text-xs font-normal text-navy/70">{{ kb(f.sizeBytes) }}</span></td>
                <td class="px-4 py-3">{{ f.scheduleName }}</td>
                <td class="px-4 py-3">{{ f.generatedAt | date: 'medium' }}</td>
                <td class="px-4 py-3 text-right"><button class="lx-btn-ghost" type="button" (click)="download(f)" [attr.aria-label]="'Download ' + f.filename">Download</button></td>
              </tr>
            } @empty { <tr><td colspan="4" class="px-4 py-10 text-center text-navy/70">Nothing has been produced yet.</td></tr> }
          </tbody>
        </table>
      </div>
    </section>
  `,
})
export class ScheduledReportsPage {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly days = DAYS;
  protected readonly schedules = signal<ReportSchedule[]>([]);
  protected readonly files = signal<GeneratedReport[]>([]);
  protected readonly schedulePaging = new ClientPaging(() => this.schedules());
  protected readonly filePaging = new ClientPaging(() => this.files());
  protected readonly notice = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly form = this.fb.group({
    name: ['', Validators.required], kind: ['operations'], format: ['xlsx'], frequency: ['WEEKLY'], dayOfWeek: ['1'], dayOfMonth: [1],
  });

  constructor() { this.load(); }

  protected kindLabel(k: string): string { return KINDS[k] ?? k; }
  protected kb(n: number): string { return n < 1024 ? `${n} B` : `${Math.round(n / 1024)} KB`; }
  protected when(s: ReportSchedule): string {
    return s.frequency === 'WEEKLY' ? `Every ${DAYS[(s.dayOfWeek ?? 1) - 1]} at 06:00` : `Day ${s.dayOfMonth} of each month at 06:00`;
  }

  protected load(): void {
    this.api.get<ReportSchedule[]>('/reports/schedules').subscribe({ next: (r) => this.schedules.set(r), error: (e) => this.error.set(errorMessage(e)) });
    this.api.get<GeneratedReport[]>('/reports/schedules/files').subscribe({ next: (r) => this.files.set(r), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected create(): void {
    this.error.set(null);
    if (this.form.invalid) { this.error.set('Give the schedule a name.'); return; }
    const v = this.form.getRawValue();
    const weekly = v.frequency === 'WEEKLY';
    this.busy.set(true);
    this.api.post('/reports/schedules', {
      name: v.name.trim(), kind: v.kind, format: v.format, frequency: v.frequency,
      dayOfWeek: weekly ? Number(v.dayOfWeek) : null, dayOfMonth: weekly ? null : Number(v.dayOfMonth),
    }).subscribe({
      next: () => { this.busy.set(false); this.form.controls.name.reset(''); this.notice.set('Schedule added.'); this.load(); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected run(s: ReportSchedule): void {
    this.error.set(null);
    this.api.post(`/reports/schedules/${s.id}/run`).subscribe({ next: () => { this.notice.set('The report was produced.'); this.load(); }, error: (e) => this.error.set(errorMessage(e)) });
  }

  protected toggle(s: ReportSchedule): void {
    this.api.put(`/reports/schedules/${s.id}/active`, { active: !s.active }).subscribe({ next: () => this.load(), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected remove(s: ReportSchedule): void {
    if (!confirm(`Delete "${s.name}" and the files it produced?`)) return;
    this.api.delete(`/reports/schedules/${s.id}`).subscribe({ next: () => { this.notice.set('Schedule deleted.'); this.load(); }, error: (e) => this.error.set(errorMessage(e)) });
  }

  protected download(f: GeneratedReport): void {
    this.api.blob(`/reports/schedules/files/${f.id}`).subscribe({ next: (r) => saveBlob(r.body as Blob, f.filename), error: (e) => this.error.set(errorMessage(e)) });
  }
}

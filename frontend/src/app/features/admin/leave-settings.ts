import { Component, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { ClientPaging } from '../../core/ui/client-paging';
import { TableSearch } from '../../core/ui/table-search';
import { Pager } from '../../core/ui/pager';
import { RowAction, RowMenu } from '../../core/ui/row-menu';
import { LxSelect } from '../../core/ui/lx-select';

interface LeaveType { code: string; name: string; annualDays: number | null; paid: boolean; active: boolean }
interface Holiday { date: string; name: string }

/** Administrators set yearly leave entitlements and the public holidays that are not counted as leave days. */
@Component({
  selector: 'lx-leave-settings',
  imports: [TableSearch, ReactiveFormsModule, DatePipe, Pager, RowMenu, LxSelect],
  template: `
    <section class="mx-auto max-w-7xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">Leave settings</h1>
      <p class="text-navy/70">Set how many working days each kind of leave allows per year, and list the public holidays that are not counted as leave days.</p>
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <h2 class="mt-6 text-sm font-semibold uppercase tracking-wide text-gold-dark">Leave types</h2>
      <div class="lx-card mt-2 overflow-x-auto p-0">
        <table class="lx-table">
          <thead><tr><th class="p-3">Type</th><th class="p-3">Days per year</th><th class="p-3">Status</th><th class="p-3"><span class="sr-only">Actions</span></th></tr></thead>
          <tbody>
            @for (t of types(); track t.code) {
              <tr class="border-t border-navy/10">
                <td class="p-3">{{ t.name }}<span class="block text-xs text-navy/70">{{ t.paid ? 'Paid' : 'Unpaid' }}</span></td>
                <td class="p-3">
                  <input class="lx-input w-28" type="number" min="0" max="366" [attr.aria-label]="'Days per year for ' + t.name" placeholder="No limit"
                         [value]="t.annualDays ?? ''" (change)="setDays(t, $any($event.target).value)" />
                </td>
                <td class="p-3"><span [class]="t.active ? 'lx-badge-ok' : 'lx-badge-neutral'">{{ t.active ? 'In use' : 'Switched off' }}</span></td>
                <td class="lx-actions"><lx-row-menu [actions]="typeActions(t)" [label]="'Actions for ' + t.name" (selected)="toggle(t)" /></td>
              </tr>
            }
          </tbody>
        </table>
      </div>
      <p class="mt-2 text-xs text-navy/70">Leave the days empty for no limit. Changes apply to new requests; leave already approved is not changed.</p>

      <div class="mt-8 flex flex-wrap items-end justify-between gap-3">
        <h2 class="text-sm font-semibold uppercase tracking-wide text-gold-dark">Public holidays</h2>
        <div class="flex items-center gap-2"><label class="lx-label mb-0" for="hy">Year</label>
          <select id="hy" class="lx-input w-28" [value]="year()" (change)="changeYear($any($event.target).value)">
            @for (y of years; track y) { <option [value]="y">{{ y }}</option> }
          </select></div>
      </div>
      <form [formGroup]="form" (ngSubmit)="add()" class="mt-2 flex flex-wrap items-end gap-3" novalidate>
        <div><label class="lx-label" for="hd">Date</label><input id="hd" class="lx-input" type="date" formControlName="date" /></div>
        <div class="min-w-56 flex-1"><label class="lx-label" for="hn">Name</label><input id="hn" class="lx-input" maxlength="100" formControlName="name" placeholder="e.g. Eid al-Fitr" /></div>
        <button class="lx-btn-primary" type="submit" [disabled]="busy()">Add holiday</button>
      </form>
      <lx-table-search [paging]="paging" />
      <div class="lx-card mt-3 overflow-x-auto p-0">
        <table class="lx-table">
          <thead><tr><th class="p-3">Date</th><th class="p-3">Holiday</th><th class="p-3"><span class="sr-only">Actions</span></th></tr></thead>
          <tbody>
            @for (h of paging.rows(); track h.date) {
              <tr class="border-t border-navy/10">
                <td class="p-3">{{ h.date | date: 'EEE d MMM y' }}</td><td class="p-3">{{ h.name }}</td>
                <td class="lx-actions"><lx-row-menu [actions]="holidayActions" [label]="'Actions for ' + h.name" (selected)="remove(h)" /></td>
              </tr>
            } @empty { <tr><td class="p-6 text-center text-navy/70" colspan="3">No public holidays listed for {{ year() }}.</td></tr> }
          </tbody>
        </table>
        <lx-pager [hideWhenFits]="true" [page]="paging.page()" [size]="paging.size()" [total]="paging.total()" (pageChange)="paging.goto($event)" (sizeChange)="paging.setSize($event)" />
      </div>
    </section>
  `,
})
export class LeaveSettings {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly types = signal<LeaveType[]>([]);
  protected readonly holidays = signal<Holiday[]>([]);
  protected readonly year = signal(new Date().getFullYear());
  protected readonly years = Array.from({ length: 6 }, (_, i) => new Date().getFullYear() - 1 + i);
  protected readonly busy = signal(false);
  protected readonly notice = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly form = this.fb.group({ date: ['', Validators.required], name: ['', Validators.required] });
  protected readonly paging = new ClientPaging(() => this.holidays());
  protected readonly holidayActions: RowAction[] = [{ id: 'remove', label: 'Remove holiday', icon: 'trash', danger: true }];

  constructor() {
    this.loadTypes();
    this.loadHolidays();
  }

  protected typeActions(t: LeaveType): RowAction[] {
    return [t.active ? { id: 'off', label: 'Switch off', icon: 'ban', danger: true } : { id: 'on', label: 'Switch on', icon: 'check' }];
  }

  private loadTypes(): void { this.api.get<LeaveType[]>('/leave/types').subscribe((r) => this.types.set(r)); }
  private loadHolidays(): void { this.api.get<Holiday[]>(`/leave/holidays?year=${this.year()}`).subscribe((r) => this.holidays.set(r)); }

  protected changeYear(value: string): void { this.year.set(Number(value)); this.loadHolidays(); }

  protected setDays(t: LeaveType, raw: string): void {
    const days = raw.trim() === '' ? null : Number(raw);
    if (days !== null && (!Number.isInteger(days) || days < 0 || days > 366)) { this.error.set('Days per year must be a whole number from 0 to 366.'); this.loadTypes(); return; }
    this.save(t, days, t.active);
  }

  protected toggle(t: LeaveType): void { this.save(t, t.annualDays, !t.active); }

  private save(t: LeaveType, annualDays: number | null, active: boolean): void {
    this.error.set(null);
    this.api.put(`/leave/types/${t.code}`, { annualDays, active }).subscribe({
      next: () => { this.notice.set(`${t.name} updated.`); this.loadTypes(); },
      error: (e) => { this.error.set(errorMessage(e)); this.loadTypes(); },
    });
  }

  protected add(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); this.error.set('Enter the date and the name of the holiday.'); return; }
    this.busy.set(true);
    this.error.set(null);
    const v = this.form.getRawValue();
    this.api.post('/leave/holidays', v).subscribe({
      next: () => {
        this.busy.set(false); this.notice.set('Holiday added.'); this.form.reset({ date: '', name: '' });
        this.year.set(Number(v.date.slice(0, 4))); this.loadHolidays();
      },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected remove(h: Holiday): void {
    this.error.set(null);
    this.api.delete(`/leave/holidays/${h.date}`).subscribe({
      next: () => { this.notice.set(`${h.name} removed.`); this.loadHolidays(); },
      error: (e) => this.error.set(errorMessage(e)),
    });
  }
}

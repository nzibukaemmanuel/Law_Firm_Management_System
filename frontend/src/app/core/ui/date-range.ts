import { DatePipe } from '@angular/common';
import { Component, input, output } from '@angular/core';
import { Icon } from './icon';

/**
 * "Start date -> End date" filter. Each end looks like a soft grey field with a calendar icon; a real date input sits
 * invisibly on top, so the browser's own picker, keyboard entry and screen-reader support all keep working.
 * Values are ISO dates (yyyy-mm-dd), or '' when empty.
 */
@Component({
  selector: 'lx-date-range',
  imports: [DatePipe, Icon],
  host: { class: 'inline-flex items-center gap-2' },
  template: `
    <label class="lx-date" [class.lx-date-set]="from()">
      <span class="truncate">{{ from() ? (from() | date: 'mediumDate') : startLabel() }}</span><lx-icon name="calendar" [size]="18" />
      <input type="date" [id]="idPrefix() + '-f'" [attr.aria-label]="startLabel()" [value]="from()" [max]="to() || null" (click)="open($event)" (change)="fromChange.emit($any($event.target).value)" />
    </label>
    <span class="text-navy/70" aria-hidden="true"><lx-icon name="arrow" [size]="16" /></span>
    <label class="lx-date" [class.lx-date-set]="to()">
      <span class="truncate">{{ to() ? (to() | date: 'mediumDate') : endLabel() }}</span><lx-icon name="calendar" [size]="18" />
      <input type="date" [id]="idPrefix() + '-t'" [attr.aria-label]="endLabel()" [value]="to()" [min]="from() || null" (click)="open($event)" (change)="toChange.emit($any($event.target).value)" />
    </label>
  `,
})
export class DateRange {
  readonly from = input('');
  readonly to = input('');
  readonly idPrefix = input('dr');
  readonly startLabel = input('Start date');
  readonly endLabel = input('End date');
  readonly fromChange = output<string>();
  readonly toChange = output<string>();

  protected open(e: Event): void {
    try { (e.target as HTMLInputElement).showPicker(); } catch { /* the browser has no picker, or it is already open */ }
  }
}

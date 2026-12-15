import { Component, input, Signal } from '@angular/core';
import { Icon } from './icon';

/** What the search box needs from a table's paging: ClientPaging and ServerPaging both fit. */
export interface SearchablePaging {
  readonly query: Signal<string>;
  readonly total: Signal<number>;
  /** Rows before searching, when the table knows it (tables paged by the server do not). */
  readonly all?: Signal<number>;
  setQuery(q: string): void;
}

/**
 * Search box for a table that is paged in the browser (see ClientPaging) or by the server (ServerPaging). Type words; a row stays when every word
 * appears somewhere in it (names, references, dates, amounts, statuses). Put it just above the table's card.
 */
@Component({
  selector: 'lx-table-search',
  imports: [Icon],
  host: { class: 'mb-3 flex flex-wrap items-center gap-3' },
  template: `
    <div class="relative w-full max-w-sm">
      <span class="pointer-events-none absolute left-3 top-1/2 -translate-y-1/2 text-navy/70"><lx-icon name="search" [size]="18" /></span>
      <input type="search" class="lx-input pl-10 pr-9" [placeholder]="placeholder()" [attr.aria-label]="label()" [value]="paging().query()"
             (input)="paging().setQuery($any($event.target).value)" (keydown.escape)="paging().setQuery('')" />
      @if (paging().query()) {
        <button type="button" class="absolute right-2 top-1/2 -translate-y-1/2 rounded p-1 text-navy/70 hover:text-navy" aria-label="Clear search" (click)="paging().setQuery('')"><lx-icon name="close" [size]="16" /></button>
      }
    </div>
    @if (paging().query()) { <p class="text-sm text-navy/70" role="status">{{ paging().total() }} {{ paging().all ? 'of ' + paging().all!() + ' shown' : 'found' }}</p> }
  `,
})
export class TableSearch {
  readonly paging = input.required<SearchablePaging>();
  readonly placeholder = input('Search this table');
  readonly label = input('Search this table');
}

import { Component, computed, input, output } from '@angular/core';
import { Icon } from './icon';
import { LxSelect } from './lx-select';

export const PAGE_SIZES = [10, 25, 50, 100] as const;
let nextId = 0;

/**
 * Table footer: "1-10 of 53", a rows-per-page choice and previous/next with page numbers. Pages are 0-based.
 * Works for server-paged lists (react to the outputs by reloading) and for in-memory lists (see ClientPaging).
 */
@Component({
  selector: 'lx-pager',
  imports: [LxSelect, Icon],
  template: `
    @if (visible()) {
    <div class="flex flex-col gap-3 border-t border-navy/10 px-4 py-3 text-sm text-navy/80 sm:flex-row sm:items-center sm:justify-between">
      <div class="flex flex-wrap items-center gap-x-4 gap-y-2">
        <label class="flex items-center gap-2" [for]="id">Rows per page
          <select [id]="id" class="lx-input !w-auto !py-1" (change)="changeSize($event)">
            @for (s of sizes(); track s) { <option [value]="s" [selected]="s === size()">{{ s }}</option> }
          </select>
        </label>
        <span aria-live="polite">{{ from() }}-{{ to() }} of {{ total() }}</span>
      </div>
      @if (pageCount() > 1) {
        <nav class="flex items-center gap-1" aria-label="Pagination">
          <button type="button" class="rounded-lg p-2 hover:bg-navy/5 disabled:opacity-40" aria-label="Previous page" [disabled]="page() === 0" (click)="pageChange.emit(page() - 1)">
            <lx-icon name="chevron-left" [size]="18" /></button>
          @for (p of pages(); track $index) {
            @if (p < 0) { <span class="px-1 text-navy/50" aria-hidden="true">…</span> }
            @else {
              <button type="button" class="min-w-9 rounded-lg px-2 py-1.5 text-sm" [class]="p === page() ? 'bg-navy font-semibold text-white' : 'hover:bg-navy/5'"
                      [attr.aria-current]="p === page() ? 'page' : null" [attr.aria-label]="'Page ' + (p + 1)" (click)="pageChange.emit(p)">{{ p + 1 }}</button>
            }
          }
          <button type="button" class="rounded-lg p-2 hover:bg-navy/5 disabled:opacity-40" aria-label="Next page" [disabled]="page() + 1 >= pageCount()" (click)="pageChange.emit(page() + 1)">
            <lx-icon name="chevron-right" [size]="18" /></button>
        </nav>
      }
    </div>
    }
  `,
})
export class Pager {
  readonly page = input.required<number>();
  readonly size = input(10);
  readonly total = input.required<number>();
  readonly sizes = input<readonly number[]>(PAGE_SIZES);
  /** Hide the whole footer when everything already fits on the smallest page size. */
  readonly hideWhenFits = input(false);
  protected readonly visible = computed(() => !this.hideWhenFits() || this.total() > this.sizes()[0]);
  readonly pageChange = output<number>();
  readonly sizeChange = output<number>();

  protected readonly id = `pager-size-${nextId++}`;
  protected readonly pageCount = computed(() => Math.max(1, Math.ceil(this.total() / this.size())));
  protected readonly from = computed(() => (this.total() === 0 ? 0 : this.page() * this.size() + 1));
  protected readonly to = computed(() => Math.min(this.total(), (this.page() + 1) * this.size()));
  /** First, last, the current page and its neighbours; -1 marks a gap. */
  protected readonly pages = computed(() => {
    const n = this.pageCount(), cur = this.page();
    const keep = new Set([0, n - 1, cur - 1, cur, cur + 1].filter((p) => p >= 0 && p < n));
    const out: number[] = [];
    let last = -1;
    for (const p of [...keep].sort((a, b) => a - b)) {
      if (last >= 0 && p - last > 1) out.push(-1);
      out.push(p);
      last = p;
    }
    return out;
  });

  protected changeSize(e: Event): void { this.sizeChange.emit(Number((e.target as HTMLSelectElement).value)); }
}

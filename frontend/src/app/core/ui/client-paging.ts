import { computed, signal } from '@angular/core';

/** Paging for lists that are already in memory: bind `rows()` to the table and the rest to <lx-pager>. */
export class ClientPaging<T> {
  readonly size = signal(10);
  private readonly requested = signal(0);
  readonly total = computed(() => this.source().length);
  /** Always inside the valid range, even after the list shrinks. */
  readonly page = computed(() => Math.min(this.requested(), Math.max(0, Math.ceil(this.total() / this.size()) - 1)));
  readonly rows = computed(() => this.source().slice(this.page() * this.size(), (this.page() + 1) * this.size()));

  constructor(private readonly source: () => readonly T[]) {}

  goto(page: number): void { this.requested.set(Math.max(0, page)); }
  setSize(size: number): void { this.size.set(size); this.requested.set(0); }
}

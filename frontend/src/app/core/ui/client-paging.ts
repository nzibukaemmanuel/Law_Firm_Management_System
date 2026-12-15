import { computed, signal } from '@angular/core';

/** Every word of a search must appear somewhere in the row's text (ids are skipped; nested values are included). */
function haystack(value: unknown, depth = 0, out: string[] = []): string {
  if (value == null || depth > 3) return out.join(' ');
  if (typeof value === 'string' || typeof value === 'number' || typeof value === 'boolean') out.push(String(value).toLowerCase());
  else if (Array.isArray(value)) for (const v of value) haystack(v, depth + 1, out);
  else if (typeof value === 'object') for (const [k, v] of Object.entries(value)) if (k !== 'id' && !k.endsWith('Id')) haystack(v, depth + 1, out);
  return out.join(' ');
}

/** Paging (and searching) for lists that are already in memory: bind `rows()` to the table and the rest to <lx-pager>. */
export class ClientPaging<T> {
  readonly size = signal(10);
  private readonly requested = signal(0);
  /** The page asked for, even while the list is still loading (so a reload can come back to it). */
  readonly wanted = this.requested.asReadonly();
  /** What is typed in the table's search box. */
  readonly query = signal('');
  /** Everything the table holds, before searching. */
  readonly all = computed(() => this.source().length);
  /** The rows that match the search (all of them when it is empty). */
  readonly filtered = computed<readonly T[]>(() => {
    const words = this.query().trim().toLowerCase().split(/\s+/).filter(Boolean);
    if (!words.length) return this.source();
    return this.source().filter((row) => { const text = haystack(row); return words.every((w) => text.includes(w)); });
  });
  readonly total = computed(() => this.filtered().length);
  /** Always inside the valid range, even after the list shrinks. */
  readonly page = computed(() => Math.min(this.requested(), Math.max(0, Math.ceil(this.total() / this.size()) - 1)));
  readonly rows = computed(() => this.filtered().slice(this.page() * this.size(), (this.page() + 1) * this.size()));

  constructor(private readonly source: () => readonly T[]) {}

  goto(page: number): void { this.requested.set(Math.max(0, page)); }
  setSize(size: number): void { this.size.set(size); this.requested.set(0); }
  setQuery(q: string): void { this.query.set(q); this.requested.set(0); }
}

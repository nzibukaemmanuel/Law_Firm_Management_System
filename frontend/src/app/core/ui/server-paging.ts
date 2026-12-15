import { signal } from '@angular/core';

/** The shape of a server page (the API's PageResponse). */
export interface PageResult<T> { items: T[]; page: number; size: number; totalElements: number; totalPages: number; }

/**
 * Paging and searching done by the server, for tables that can grow past what is sensible to load at once.
 * It has the same surface as ClientPaging, so <lx-pager> and <lx-table-search> work with either.
 * The owner supplies `reload`, which should fetch with {@link params} and hand the answer to {@link apply}.
 */
export class ServerPaging<T> {
  readonly size = signal(10);
  /** The page shown, 0-based. */
  readonly page = signal(0);
  /** Same as {@link page}: kept so the address bar code reads the same for both kinds of paging. */
  readonly wanted = this.page.asReadonly();
  /** What is typed in the search box; the table reloads shortly after typing stops. */
  readonly query = signal('');
  readonly rows = signal<readonly T[]>([]);
  /** Rows that match the search and filters, across all pages. */
  readonly total = signal(0);
  private timer: ReturnType<typeof setTimeout> | undefined;

  constructor(private readonly reload: () => void, private readonly delayMs = 300) {}

  goto(page: number): void { this.page.set(Math.max(0, page)); }
  setSize(size: number): void { this.size.set(size); this.page.set(0); }
  setQuery(q: string): void {
    this.query.set(q);
    this.page.set(0);
    clearTimeout(this.timer);
    this.timer = setTimeout(() => this.reload(), this.delayMs);
  }

  /** The paging and search part of the request: `page=0&size=10&q=...`. */
  params(): string {
    const q = this.query().trim();
    return `page=${this.page()}&size=${this.size()}` + (q ? `&q=${encodeURIComponent(q)}` : '');
  }

  /** Shows a server page. If the table shrank so this page no longer exists, it steps back to the last one. */
  apply(p: PageResult<T>): void {
    if (!p.items.length && p.totalElements > 0 && p.page > 0) {
      this.page.set(Math.max(0, p.totalPages - 1));
      this.reload();
      return;
    }
    this.rows.set(p.items);
    this.total.set(p.totalElements);
  }
}

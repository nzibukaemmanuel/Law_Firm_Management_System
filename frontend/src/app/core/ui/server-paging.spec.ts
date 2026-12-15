import { vi } from 'vitest';
import { ServerPaging } from './server-paging';

const page = (items: number[], total: number, p = 0, size = 10) => ({ items, page: p, size, totalElements: total, totalPages: Math.ceil(total / size) });

describe('ServerPaging', () => {
  beforeEach(() => vi.useFakeTimers());
  afterEach(() => vi.useRealTimers());

  it('builds the paging and search part of a request', () => {
    const p = new ServerPaging<number>(() => undefined);
    expect(p.params()).toBe('page=0&size=10');
    p.setSize(25); p.goto(2); p.query.set('  lease & terms ');
    expect(p.params()).toBe('page=2&size=25&q=lease%20%26%20terms');
  });

  it('reloads once, a moment after typing stops, from the first page', () => {
    const reload = vi.fn();
    const p = new ServerPaging<number>(reload);
    p.goto(3);
    p.setQuery('a'); p.setQuery('ab'); p.setQuery('abc');
    expect(p.page()).toBe(0);
    vi.advanceTimersByTime(299);
    expect(reload).not.toHaveBeenCalled();
    vi.advanceTimersByTime(1);
    expect(reload).toHaveBeenCalledTimes(1);
  });

  it('shows what the server sent', () => {
    const p = new ServerPaging<number>(() => undefined);
    p.apply(page([1, 2, 3], 3));
    expect(p.rows()).toEqual([1, 2, 3]);
    expect(p.total()).toBe(3);
  });

  it('steps back to the last page when the table shrank under it', () => {
    const reload = vi.fn();
    const p = new ServerPaging<number>(reload);
    p.goto(4);
    p.apply(page([], 21, 4));
    expect(p.page()).toBe(2);
    expect(reload).toHaveBeenCalledTimes(1);
    expect(p.total()).toBe(0); // not shown until the reload answers
  });

  it('shows an empty table when nothing matches (no reload loop)', () => {
    const reload = vi.fn();
    const p = new ServerPaging<number>(reload);
    p.goto(2);
    p.apply(page([], 0, 2));
    expect(reload).not.toHaveBeenCalled();
    expect(p.rows()).toEqual([]);
  });
});

import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { DayEndPage } from './day-end-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const line = (method: string, expected: number, payments = 0) => ({ method, expected, payments, takenOut: 0, counted: null, difference: null });
const day = (over: object = {}) => ({ date: '2026-12-18', closed: false, closing: null, canClose: true, expectedTotal: 90000, countedTotal: null, differenceTotal: null,
  lines: [line('CASH', 50000, 2), line('BANK_TRANSFER', 40000, 1), line('MOBILE_MONEY', 0), line('CARD', 0), line('CHEQUE', 0)],
  payments: [{ invoiceId: 'i1', invoiceNumber: 'INV-1', clientName: 'Mukamana', method: 'CASH', reference: 'R1', amount: 50000, reversed: false, recordedBy: 'Ann' }], ...over });

function setup(d = day()) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(DayEndPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne((r) => r.url.includes('/billing/day-end?date=')).flush(env(d));
  ctl.expectOne((r) => r.url.endsWith('/billing/day-end/recent')).flush(env([]));
  f.detectChanges();
  return { f, c: f.componentInstance as any, ctl, el: f.nativeElement as HTMLElement };
}

describe('Day-end close page: closing', () => {
  it('closes the day with the counts and the note, and shows it as closed', () => {
    const { f, c, ctl, el } = setup();
    c.setCount('CASH', '45000');
    c.setCount('BANK_TRANSFER', '40000');
    c.notes.set('  A client took change  ');
    c.close();
    const req = ctl.expectOne((r) => r.method === 'POST' && r.url.endsWith('/billing/day-end'));
    expect(req.request.body).toEqual({ date: '2026-12-18', counts: [{ method: 'CASH', counted: 45000 }, { method: 'BANK_TRANSFER', counted: 40000 }], notes: 'A client took change' });
    req.flush(env(day({ closed: true, canClose: false, countedTotal: 85000, differenceTotal: -5000, closing: { closedBy: 'Ann', closedAt: '2026-12-18T16:00:00Z', notes: 'A client took change' },
      lines: [{ ...line('CASH', 50000, 2), counted: 45000, difference: -5000 }, { ...line('BANK_TRANSFER', 40000, 1), counted: 40000, difference: 0 }] })));
    ctl.expectOne((r) => r.url.endsWith('/billing/day-end/recent')).flush(env([]));
    f.detectChanges();
    expect(el.textContent).toContain('The day is closed.');
    expect(el.textContent).toContain('Closed by');
    expect(el.textContent).toContain('A client took change');
    expect(el.querySelector('textarea')).toBeNull();
  });

  it('hides the counting form for someone who cannot close and shows why a close was refused', () => {
    const { c, ctl, el } = setup(day({ canClose: false }));
    expect(el.querySelector('#de-CASH')).toBeNull();
    c.setCount('CASH', '1');
    c.day.update((d: any) => ({ ...d, canClose: true }));
    c.setCount('CASH', '50000'); c.setCount('BANK_TRANSFER', '40000');
    c.close();
    ctl.expectOne((r) => r.method === 'POST').flush({ success: false, error: { code: 'CONFLICT', message: 'This day is already closed' } }, { status: 409, statusText: 'Conflict' });
    expect(c.error()).toContain('already closed');
  });

  it('opens another day and ignores a slow answer for the previous one', () => {
    const { c, ctl } = setup();
    c.pick('2026-12-10');
    c.pick('2026-12-11');
    const [first, second] = ctl.match((r) => r.url.includes('/billing/day-end?date='));
    second.flush(env(day({ date: '2026-12-11' })));
    first.flush(env(day({ date: '2026-12-10' })));
    expect(c.day().date).toBe('2026-12-11');
  });
});

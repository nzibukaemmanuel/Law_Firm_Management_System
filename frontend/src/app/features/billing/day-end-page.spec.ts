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

describe('Day-end close page', () => {
  it('shows what was recorded for each method and the payments of the day', () => {
    const { el } = setup();
    expect(el.textContent).toContain('Cash');
    expect(el.textContent).toContain('INV-1');
    expect(el.textContent).toContain('2 payment(s)');
  });

  it('works out the difference as the count is typed and asks for a note only when it is off', () => {
    const { f, c, el } = setup();
    c.setCount('CASH', '50000');
    c.setCount('BANK_TRANSFER', '40000');
    f.detectChanges();
    expect(c.totalDiff()).toBe(0);
    expect(c.needsNote()).toBe(false);
    c.setCount('CASH', '45000');
    f.detectChanges();
    expect(c.totalDiff()).toBe(-5000);
    expect(c.needsNote()).toBe(true);
    expect(el.textContent).toContain('required: the count does not match');
  });

  it('refuses to close until every method with payments is counted', () => {
    const { c, ctl } = setup();
    c.setCount('CASH', '50000');
    c.close();
    ctl.expectNone((r) => r.method === 'POST');
    expect(c.error()).toContain('Count the money held');
  });
});

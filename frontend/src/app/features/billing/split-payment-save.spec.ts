import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { SplitPayment } from './split-payment';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const open = [
  { id: 'i1', invoiceNumber: 'INV-1', matterReference: 'M-1', dueDate: '2026-11-01', balance: 100000, overdue: true },
  { id: 'i2', invoiceNumber: 'INV-2', matterReference: 'M-2', dueDate: '2026-12-30', balance: 60000, overdue: false },
];
const client = { id: 'c1', displayName: 'Mukamana Ltd', reference: 'CL-1' };

function setup() {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(SplitPayment);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  const c = f.componentInstance as any;
  c.pick(client);
  ctl.expectOne((r) => r.url.endsWith('/billing/clients/c1/open-invoices')).flush(env(open));
  f.detectChanges();
  return { f, c, ctl, el: f.nativeElement as HTMLElement };
}

describe('Split payment dialog: saving', () => {
  it('refuses an empty split, an amount above a balance and a missing reference', () => {
    const { c, ctl } = setup();
    c.save(false);
    expect(c.error()).toContain('at least one invoice');
    c.setAmount('i2', '70000');
    c.save(false);
    expect(c.error()).toContain('only needs');
    c.setAmount('i2', '60000');
    c.save(false);
    expect(c.error()).toContain('reference');
    ctl.expectNone((r) => r.method === 'POST');
  });

  it('sends the parts as one request and shows where the money went', () => {
    const { f, c, ctl, el } = setup();
    let emitted: unknown;
    c.done.subscribe((r: unknown) => (emitted = r));
    c.setAmount('i1', '100000');
    c.setAmount('i2', '30000');
    c.reference.set('BK-77');
    c.save(false);
    const req = ctl.expectOne((r) => r.method === 'POST' && r.url.endsWith('/billing/payments/split'));
    expect(req.request.body.allocations).toEqual([{ invoiceId: 'i1', amount: 100000 }, { invoiceId: 'i2', amount: 30000 }]);
    expect(req.request.body.reference).toBe('BK-77');
    expect(req.request.body.idempotencyKey.length).toBeGreaterThan(8);
    req.flush(env({ group: 'g', total: 130000, applied: [{ invoiceId: 'i1', invoiceNumber: 'INV-1', amount: 100000, status: 'PAID', balance: 0 }, { invoiceId: 'i2', invoiceNumber: 'INV-2', amount: 30000, status: 'PARTIALLY_PAID', balance: 30000 }] }));
    f.detectChanges();
    expect(el.textContent).toContain('shared over 2 invoice(s)');
    expect(emitted).toBeTruthy();
  });

  it('keeps the same key for a retry and offers to record anyway when the reference was used', () => {
    const { c, ctl } = setup();
    c.setAmount('i1', '1000');
    c.reference.set('BK-1');
    c.save(false);
    const first = ctl.expectOne((r) => r.method === 'POST');
    const key = first.request.body.idempotencyKey;
    first.flush({ success: false, error: { code: 'DUPLICATE_REFERENCE', message: 'The reference BK-1 was already used' } }, { status: 409, statusText: 'Conflict' });
    expect(c.duplicate()).toBe(true);
    c.save(true);
    const second = ctl.expectOne((r) => r.method === 'POST');
    expect(second.request.body.idempotencyKey).toBe(key);
    expect(second.request.body.confirmDuplicate).toBe(true);
  });

  it('says when the client has nothing to pay and lets the user change client', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
    const f = TestBed.createComponent(SplitPayment);
    const ctl = TestBed.inject(HttpTestingController);
    f.detectChanges();
    const c = f.componentInstance as any;
    c.pick(client);
    ctl.expectOne((r) => r.url.endsWith('/open-invoices')).flush(env([]));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('no invoice waiting for payment');
    c.reset();
    expect(c.client()).toBeNull();
  });
});

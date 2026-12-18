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

describe('Split payment dialog', () => {
  it('lists the client\'s open invoices and shares the money oldest due first', () => {
    const { f, c, el } = setup();
    expect(el.textContent).toContain('INV-1');
    expect(el.textContent).toContain('overdue');
    c.received.set('130000');
    c.autoShare();
    f.detectChanges();
    expect(c.amounts()).toEqual({ i1: '100000', i2: '30000' });
    expect(c.shared()).toBe(130000);
    expect(c.error()).toBeNull();
  });

  it('says so when more money was received than the invoices need', () => {
    const { c } = setup();
    c.received.set('200000');
    c.autoShare();
    expect(c.amounts()).toEqual({ i1: '100000', i2: '60000' });
    expect(c.error()).toContain('40,000');
  });
});

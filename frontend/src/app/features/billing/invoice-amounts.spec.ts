import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const pg = (items: unknown[]) => ({ items, page: 0, size: 20, totalElements: items.length, totalPages: 1 });
const client = { id: 'c1', reference: 'CL-1', displayName: 'Acme Ltd', type: 'CORPORATE', status: 'ACTIVE', createdAt: 'x' };
const detail = (status: string, paid: number) => ({ summary: { id: 'i1', invoiceNumber: 'LEX-1', clientName: 'Acme Ltd', status, total: 1770000, paidAmount: paid, balance: 1770000 - paid, overdue: false },
  taxRate: 18, subtotal: 1500000, taxAmount: 270000, items: [], payments: [], credits: [], refunds: [] });

type Form = { setLine(i: number, f: string, v: string | number): void; invForm: { patchValue(v: object): void }; invTotals(): Record<string, number | boolean>; createInvoice(): void; openInvoice(): void; pickClient(c: unknown): void };

function open(perms = ['BILLING_WRITE', 'PAYMENT_RECORD']) {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: (c: string[]) => c.some((x) => perms.includes(x)) } }] });
  const f = TestBed.createComponent(BillingPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([])));
  const c = f.componentInstance as unknown as Form;
  c.openInvoice();
  ctl.expectOne('/api/v1/clients?size=20').flush(env(pg([client])));
  c.pickClient(client);
  ctl.expectOne('/api/v1/matters?size=100&client=c1').flush(env(pg([])));
  f.detectChanges();
  return { f, ctl, c, el: f.nativeElement as HTMLElement };
}

describe('New invoice: amounts and instalments', () => {
  it('works out tax, total and what is still to pay from the rate that is typed', () => {
    const { f, c, el } = open();
    c.setLine(0, 'unit', 1500000);
    c.invForm.patchValue({ taxRate: 18, paidNow: 500000 });
    f.detectChanges();
    expect(c.invTotals()).toMatchObject({ subtotal: 1500000, tax: 270000, total: 1770000, paid: 500000, left: 1270000, over: false });
    const text = el.querySelector('dl')?.textContent?.replace(/\s+/g, ' ') ?? '';
    expect(text).toContain('Tax (18%)');
    expect(text).toContain('RWF 270,000');
    expect(text).toContain('RWF 1,770,000');
    expect(text).toContain('RWF 1,270,000');
  });

  it('does not offer the paid fields to someone who cannot record payments', () => {
    const { el } = open(['BILLING_WRITE']);
    expect(el.querySelector('#iv-paid')).toBeNull();
  });

  it('refuses an amount paid that is more than the total, without calling the server', () => {
    const { f, ctl, c, el } = open();
    c.setLine(0, 'unit', 100000);
    c.invForm.patchValue({ taxRate: 0, paidNow: 150000 });
    c.createInvoice();
    f.detectChanges();
    ctl.expectNone('/api/v1/billing/invoices');
    expect(el.textContent).toContain('more than the invoice total');
  });

  it('creates the invoice, issues it and records the part already paid', () => {
    const { f, ctl, c } = open();
    c.setLine(0, 'unit', 1500000);
    c.invForm.patchValue({ taxRate: 18, paidNow: 500000, paidMethod: 'BANK_TRANSFER', paidReference: 'TX-1' });
    c.createInvoice();
    const create = ctl.expectOne('/api/v1/billing/invoices');
    expect(create.request.body).toMatchObject({ clientId: 'c1', matterId: null, taxRate: 18, items: [{ description: 'Professional fees', quantity: 1, unitAmount: 1500000 }] });
    create.flush(env(detail('DRAFT', 0)));
    ctl.expectOne('/api/v1/billing/invoices/i1/issue').flush(env(detail('ISSUED', 0)));
    const pay = ctl.expectOne('/api/v1/billing/invoices/i1/payments');
    expect(pay.request.body).toMatchObject({ amount: 500000, method: 'BANK_TRANSFER', reference: 'TX-1' });
    pay.flush(env(detail('PARTIALLY_PAID', 500000)));
    ctl.match((r) => r.url.startsWith('/api/v1/billing/invoices/page')).forEach((r) => r.flush(env(pg([]))));
    ctl.match((r) => r.url.includes('summary')).forEach((r) => r.flush(env({})));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('LEX-1');
  });

  it('creates only a draft when nothing has been paid', () => {
    const { ctl, c } = open();
    c.setLine(0, 'unit', 200000);
    c.invForm.patchValue({ taxRate: 0, paidNow: 0 });
    c.createInvoice();
    ctl.expectOne('/api/v1/billing/invoices').flush(env(detail('DRAFT', 0)));
    ctl.expectNone('/api/v1/billing/invoices/i1/issue');
  });
});

import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { PortalPage } from './portal-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const HOME = {
  nextAppointment: null, unreadMessages: 0, unpaidInvoices: 1, overdueInvoices: 0, balanceDue: 200000, newDocuments: 0, pendingUploads: 0,
  pendingAppointments: 0, activeMatters: 0, paidTotal: 100000, lastPayment: { amount: 100000, paidOn: '2026-12-18', invoiceNumber: 'LEX-2026-0007' },
};

function setup(home: object) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const ctl = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(PortalPage);
  f.detectChanges();
  ctl.expectOne('/api/v1/portal/me').flush(env({ clientName: 'Acme Ltd', clientReference: 'CL-1', fullName: 'Aline' }));
  ctl.expectOne('/api/v1/portal/home').flush(env(home));
  ctl.expectOne('/api/v1/portal/feedback/pending').flush(env([]));
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}

describe('Portal: what the client has paid', () => {
  it('shows what is still to pay, what has been paid, and the last payment on the home screen', () => {
    const { el } = setup(HOME);
    const text = el.textContent?.replace(/\s+/g, ' ') ?? '';
    expect(text).toContain('RWF 200,000');
    expect(text).toContain('RWF 100,000');
    expect(text).toContain('paid so far');
    expect(text).toContain('Last payment');
    expect(text).toContain('LEX-2026-0007');
  });

  it('tells the client a payment is waiting for the firm to confirm', () => {
    const { el } = setup({ ...HOME, paidTotal: 0, lastPayment: null, waitingPayments: 1, waitingPaymentAmount: 40000 });
    const text = el.textContent?.replace(/\s+/g, ' ') ?? '';
    expect(text).toContain('RWF 40,000');
    expect(text).toContain('waiting for the firm to confirm your payment');
  });

  it('shows no "paid so far" card before anything has been paid', () => {
    const { el } = setup({ ...HOME, paidTotal: 0, lastPayment: null });
    expect(el.textContent).not.toContain('paid so far');
  });

  it('lists each payment on the invoice with the amount paid and the balance', () => {
    const { f, ctl, el } = setup(HOME);
    ([...el.querySelectorAll('[role=tab]')].find((b) => b.textContent?.includes('Invoices')) as HTMLButtonElement).click();
    ctl.match((r) => r.url.includes('/portal/invoices')).forEach((r) => r.flush(env([{ id: 'i1', invoiceNumber: 'LEX-2026-0007', matterReference: '-', status: 'PARTIALLY_PAID',
      total: 300000, paidAmount: 100000, balance: 200000, issuedOn: '2026-12-01', lines: [{ description: 'Fee', amount: 300000 }],
      payments: [{ paidOn: '2026-12-18', amount: 100000, method: 'MOBILE_MONEY' }] }])));
    ctl.match((r) => r.url.includes('/portal/')).forEach((r) => r.flush(env([])));
    f.detectChanges();
    const text = el.textContent?.replace(/\s+/g, ' ') ?? '';
    expect(text).toContain('Payments received');
    expect(text.replace(/\s+/g, '')).toContain('PaidRWF100,000');
    expect(text.replace(/\s+/g, '')).toContain('BalanceRWF200,000');
  });
});

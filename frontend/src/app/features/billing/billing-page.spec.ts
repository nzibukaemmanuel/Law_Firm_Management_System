import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const summary = { id: 'i1', invoiceNumber: 'INV-2026-00001', matterId: 'm', matterReference: 'MT-1', clientName: 'Acme', status: 'ISSUED', total: 118000, paidAmount: 0, balance: 118000, overdue: false };
const detail = { summary, taxRate: 18, subtotal: 100000, taxAmount: 18000, items: [{ lineNo: 1, description: 'Fee', quantity: 1, unitAmount: 100000, amount: 100000 }], payments: [], canIssue: false, canVoid: false, canRecordPayment: true };

describe('BillingPage', () => {
  beforeEach(() => { HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); }; });

  it('lists invoices with formatted amounts', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(BillingPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/billing/invoices').flush(env([summary]));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('INV-2026-00001');
    expect(f.nativeElement.textContent).toContain('RWF 118,000');
  });

  it('reuses the same idempotency key when a failed payment is retried', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(BillingPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/billing/invoices').flush(env([summary]));
    f.detectChanges();
    (f.nativeElement.querySelector('tbody tr') as HTMLElement).click();
    ctl.expectOne('/api/v1/billing/invoices/i1').flush(env(detail));
    f.detectChanges();

    const submit = () => (f.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    submit();
    const first = ctl.expectOne('/api/v1/billing/invoices/i1/payments');
    expect(first.request.body.amount).toBe(118000);
    first.flush({ success: false, timestamp: 'x', error: { code: 'X', message: 'timeout' } }, { status: 504, statusText: 'Gateway Timeout' });
    f.detectChanges();
    submit();
    const second = ctl.expectOne('/api/v1/billing/invoices/i1/payments');
    expect(second.request.body.idempotencyKey).toBe(first.request.body.idempotencyKey);
    second.flush(env({ ...detail, summary: { ...summary, status: 'PAID', paidAmount: 118000, balance: 0 }, canRecordPayment: false }));
    ctl.match(() => true);
  });
});

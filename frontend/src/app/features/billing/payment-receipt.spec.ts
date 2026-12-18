import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const pg = (items: unknown[]) => ({ items, page: 0, size: 10, totalElements: items.length, totalPages: 1 });
const summary = { id: 'i1', invoiceNumber: 'LEX-2026-0001', matterId: 'm', matterReference: 'MT-1', clientName: 'Acme', status: 'PARTIALLY_PAID', total: 100000, paidAmount: 20000, balance: 80000, overdue: false };
const detail = { summary, taxRate: 0, subtotal: 100000, taxAmount: 0, items: [], canIssue: false, canVoid: false, canRecordPayment: true,
  payments: [
    { id: 'p1', amount: 20000, method: 'BANK_TRANSFER', reference: 'BK-1', paidOn: '2026-12-01', recordedBy: 'Ann', receiptNumber: 'REC-2026-0001' },
    { id: 'p2', amount: 30000, method: 'MOBILE_MONEY', reference: 'MM-2', paidOn: '2026-12-02', recordedBy: 'Ann', receiptNumber: 'REC-2026-0002', reversed: true, reversalReason: 'Typed twice' },
  ] };

describe('Payment receipts on the invoice window', () => {
  it('offers a receipt for a payment that counts and none for a reversed one', () => {
    HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
      { provide: AuthService, useValue: { hasAny: () => true } }] });
    const f = TestBed.createComponent(BillingPage);
    const ctl = TestBed.inject(HttpTestingController);
    f.detectChanges();
    ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([summary])));
    f.detectChanges();
    (f.nativeElement.querySelector('tbody tr') as HTMLElement).click();
    ctl.expectOne('/api/v1/billing/invoices/i1').flush(env(detail));
    f.detectChanges();
    const receipts = Array.from((f.nativeElement as HTMLElement).querySelectorAll('button')).filter((b) => b.textContent?.trim() === 'Receipt');
    expect(receipts.length).toBe(1);
    receipts[0].click();
    ctl.expectOne('/api/v1/billing/invoices/i1/payments/p1/receipt.pdf').flush(new Blob(['%PDF'], { type: 'application/pdf' }));
  });
});

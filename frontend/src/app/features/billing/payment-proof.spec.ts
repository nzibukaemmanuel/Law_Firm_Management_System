import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const pg = (items: unknown[]) => ({ items, page: 0, size: 10, totalElements: items.length, totalPages: 1 });
const summary = { id: 'i1', invoiceNumber: 'LEX-2026-0001', matterId: 'm', matterReference: 'MT-1', clientName: 'Acme', status: 'PARTIALLY_PAID', total: 100000, paidAmount: 20000, balance: 80000, overdue: false };
const proof = { id: 'f1', filename: 'slip.pdf', sizeBytes: 4, uploadedBy: 'Ann', uploadedAt: '2026-12-01T08:00:00Z' };
const detail = { summary, taxRate: 0, subtotal: 100000, taxAmount: 0, items: [], canIssue: false, canVoid: false, canRecordPayment: true,
  payments: [
    { id: 'p1', amount: 20000, method: 'BANK_TRANSFER', reference: 'BK-1', paidOn: '2026-12-01', recordedBy: 'Ann', proofs: [proof] },
    { id: 'p2', amount: 5000, method: 'CASH', paidOn: '2026-12-02', recordedBy: 'Ann', proofs: [] },
  ] };

function open(perms: string[]) {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: (c: string[]) => c.some((x) => perms.includes(x)) } }] });
  const f = TestBed.createComponent(BillingPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([summary])));
  f.detectChanges();
  (f.nativeElement.querySelector('tbody tr') as HTMLElement).click();
  ctl.expectOne('/api/v1/billing/invoices/i1').flush(env(detail));
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}

describe('Proof of a payment on the invoice window', () => {
  it('lists the proof of a payment and opens it', () => {
    const { ctl, el } = open(['PAYMENT_RECORD']);
    const link = Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Proof: slip.pdf')) as HTMLElement;
    expect(link).toBeTruthy();
    link.click();
    ctl.expectOne('/api/v1/billing/invoices/i1/payments/p1/proofs/f1').flush(new Blob(['%PDF'], { type: 'application/pdf' }));
  });

  it('lets a payment recorder add a proof and sends the file', () => {
    const { ctl, el } = open(['PAYMENT_RECORD']);
    const inputs = el.querySelectorAll('input[type="file"]');
    expect(inputs.length).toBe(2);
    const input = inputs[1] as HTMLInputElement;
    const dt = new DataTransfer();
    dt.items.add(new File(['%PDF'], 'bank.pdf', { type: 'application/pdf' }));
    input.files = dt.files;
    input.dispatchEvent(new Event('change'));
    const req = ctl.expectOne('/api/v1/billing/invoices/i1/payments/p2/proofs');
    expect(req.request.body instanceof FormData).toBe(true);
    expect((req.request.body as FormData).get('file')).toBeTruthy();
    ctl.match(() => true);
  });

  it('offers no way to add a proof to someone who cannot record payments', () => {
    const { el } = open(['BILLING_READ']);
    expect(el.querySelectorAll('input[type="file"]').length).toBe(0);
  });
});

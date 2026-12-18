import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const pg = (items: unknown[]) => ({ items, page: 0, size: 10, totalElements: items.length, totalPages: 1 });
const summary = { id: 'i1', invoiceNumber: 'LEX-2026-0001', matterId: 'm', matterReference: 'MT-1', clientName: 'Acme', status: 'PARTIALLY_PAID', total: 100000, paidAmount: 50000, balance: 50000, overdue: false };
const detail = { summary, taxRate: 0, subtotal: 100000, taxAmount: 0, items: [], canIssue: false, canVoid: false, canRecordPayment: true,
  payments: [
    { id: 'p1', amount: 20000, method: 'BANK_TRANSFER', reference: 'BK-1', paidOn: '2026-12-01', recordedBy: 'Ann' },
    { id: 'p2', amount: 30000, method: 'MOBILE_MONEY', reference: 'MM-2', paidOn: '2026-12-02', recordedBy: 'Ann', reversed: true, reversalReason: 'Typed twice' },
    { id: 'p3', amount: 5000, method: 'TRUST', reference: 'Client trust account', paidOn: '2026-12-03', recordedBy: 'Ann' },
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

describe('Reversing a payment', () => {
  it('marks a reversed payment with its reason and offers Reverse only on a cash payment', () => {
    const { el } = open(['PAYMENT_RECORD']);
    expect(el.textContent).toContain('Reversed: Typed twice');
    const buttons = Array.from(el.querySelectorAll('button')).filter((b) => b.textContent?.trim() === 'Reverse');
    expect(buttons.length).toBe(1); // not the reversed one, not the trust transfer
  });

  it('shows no Reverse button to someone who cannot record payments', () => {
    const { el } = open(['BILLING_READ']);
    expect(Array.from(el.querySelectorAll('button')).some((b) => b.textContent?.trim() === 'Reverse')).toBe(false);
  });

  it('asks for a reason and then posts the reversal', () => {
    const { f, ctl, el } = open(['PAYMENT_RECORD']);
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Reverse') as HTMLElement).click();
    f.detectChanges();
    const input = el.querySelector('#rv-r') as HTMLInputElement;
    input.value = 'Entered on the wrong invoice';
    input.dispatchEvent(new Event('input'));
    (el.querySelector('#rv-form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = ctl.expectOne('/api/v1/billing/invoices/i1/payments/p1/reverse');
    expect(req.request.body).toEqual({ reason: 'Entered on the wrong invoice' });
    req.flush(env({ approval: { id: 'a1', summary: 'Reverse a payment' } }));
    f.detectChanges();
    expect(el.textContent).toContain('Sent for approval');
  });
});

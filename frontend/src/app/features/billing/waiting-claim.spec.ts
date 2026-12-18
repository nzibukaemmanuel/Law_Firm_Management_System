import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const pg = (items: unknown[]) => ({ items, page: 0, size: 10, totalElements: items.length, totalPages: 1 });
const summary = { id: 'i1', invoiceNumber: 'LEX-2026-0001', matterId: 'm', matterReference: 'MT-1', clientName: 'Acme', status: 'ISSUED', total: 100000, paidAmount: 0, balance: 100000, overdue: false };
const detail = (waitingClaim: unknown) => ({ summary, taxRate: 0, subtotal: 100000, taxAmount: 0, items: [], payments: [], canIssue: false, canVoid: false, canRecordPayment: true, waitingClaim });

function open(claim: unknown) {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: () => true } }] });
  const f = TestBed.createComponent(BillingPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([summary])));
  f.detectChanges();
  (f.nativeElement.querySelector('tbody tr') as HTMLElement).click();
  ctl.expectOne('/api/v1/billing/invoices/i1').flush(env(detail(claim)));
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement };
}

describe('Invoice with a payment report from the client', () => {
  it('tells finance what the client reported and where to accept it', () => {
    const { el } = open({ id: 'c1', amount: 40000, method: 'BANK_TRANSFER', reference: 'BK-77', paidOn: '2026-12-01', reportedAt: '2026-12-02T08:00:00Z' });
    const banner = el.querySelector('#claim-banner');
    expect(banner?.textContent).toContain('RWF 40,000');
    expect(banner?.textContent).toContain('BK-77');
    expect(banner?.querySelector('a')?.getAttribute('href')).toBe('/portal-requests');
  });

  it('shows no banner when nothing is waiting', () => {
    const { el } = open(null);
    expect(el.querySelector('#claim-banner')).toBeNull();
  });

  it('reminds the person inside the payment form too', () => {
    const { f, el } = open({ id: 'c1', amount: 40000, method: 'MOBILE_MONEY', reference: null, paidOn: '2026-12-01', reportedAt: '2026-12-02T08:00:00Z' });
    (el.querySelector('#py-open') as HTMLElement).click();
    f.detectChanges();
    expect(el.querySelector('#claim-in-pay')?.textContent).toContain('RWF 40,000');
  });
});

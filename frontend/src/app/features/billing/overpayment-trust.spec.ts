import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const pg = (items: unknown[]) => ({ items, page: 0, size: 10, totalElements: items.length, totalPages: 1 });
const summary = { id: 'i1', invoiceNumber: 'LEX-2026-0001', matterId: 'm', matterReference: 'MT-1', clientName: 'Acme', status: 'ISSUED', total: 100000, paidAmount: 0, balance: 100000, overdue: false };
const detail = { summary, taxRate: 0, subtotal: 100000, taxAmount: 0, items: [], payments: [], canIssue: false, canVoid: false, canRecordPayment: true };

function open() {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: () => true } }] });
  const f = TestBed.createComponent(BillingPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([summary])));
  ctl.expectOne('/api/v1/billing/summary').flush(env({ outstanding: 0, overdue: 0, collectedThisMonth: 0, draftCount: 0, issuedCount: 1, withheldThisMonth: 0, creditedThisMonth: 0 }));
  f.detectChanges();
  (f.nativeElement.querySelector('tbody tr') as HTMLElement).click();
  ctl.expectOne('/api/v1/billing/invoices/i1').flush(env(detail));
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}

function fill(el: HTMLElement, id: string, value: string) {
  const i = el.querySelector('#' + id) as HTMLInputElement;
  i.value = value; i.dispatchEvent(new Event('input'));
}

describe('Payment above the balance', () => {
  it('offers to keep the extra in trust, then sends the choice', () => {
    const { f, ctl, el } = open();
    (Array.from(el.querySelectorAll('button')).find((b) => /record payment/i.test(b.textContent ?? '')) as HTMLButtonElement).click();
    f.detectChanges();
    fill(el, 'py-a', '130000');
    fill(el, 'py-r', 'BK-77');
    f.detectChanges();
    (el.querySelector('form button[type="submit"]') as HTMLButtonElement).click();
    const first = ctl.expectOne('/api/v1/billing/invoices/i1/payments');
    expect(first.request.body.excessToTrust).toBe(false);
    first.flush({ success: false, error: { code: 'OVERPAYMENT', message: 'too much' } }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    const keep = Array.from(el.querySelectorAll('button')).find((b) => /keep the extra in trust/i.test(b.textContent ?? '')) as HTMLButtonElement;
    expect(keep).toBeTruthy();
    keep.click();
    const second = ctl.expectOne('/api/v1/billing/invoices/i1/payments');
    expect(second.request.body.excessToTrust).toBe(true);
    expect(second.request.body.amount).toBe(130000);
  });

  it('says how much of a payment was kept in trust', () => {
    HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
      { provide: AuthService, useValue: { hasAny: () => true } }] });
    const f = TestBed.createComponent(BillingPage);
    const ctl = TestBed.inject(HttpTestingController);
    f.detectChanges();
    ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([summary])));
    ctl.expectOne('/api/v1/billing/summary').flush(env({ outstanding: 0, overdue: 0, collectedThisMonth: 0, draftCount: 0, issuedCount: 0, withheldThisMonth: 0, creditedThisMonth: 0 }));
    f.detectChanges();
    (f.nativeElement.querySelector('tbody tr') as HTMLElement).click();
    ctl.expectOne('/api/v1/billing/invoices/i1').flush(env({ ...detail, payments: [{ id: 'p1', amount: 100000, excessToTrust: 30000, method: 'CASH', paidOn: '2026-12-01', recordedBy: 'Ann' }] }));
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).querySelector('[data-testid="in-trust"]')?.textContent).toContain('RWF 30,000');
  });
});

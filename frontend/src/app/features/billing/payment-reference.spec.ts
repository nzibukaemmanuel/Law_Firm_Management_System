import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

type Form = {
  payForm: { patchValue(v: object): void };
  refRequired(): boolean;
  refUses(): { invoiceNumber: string }[];
  checkReference(): void;
};

function page() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: () => true } }] });
  const f = TestBed.createComponent(BillingPage);
  return { c: f.componentInstance as unknown as Form, ctl: TestBed.inject(HttpTestingController) };
}

describe('Payment reference on the billing page', () => {
  it('needs a reference for bank, card, cheque and mobile money, not for cash', () => {
    const { c } = page();
    c.payForm.patchValue({ method: 'MOBILE_MONEY' });
    expect(c.refRequired()).toBe(true);
    c.payForm.patchValue({ method: 'CASH' });
    expect(c.refRequired()).toBe(false);
  });

  it('asks the server where a typed reference was used and keeps the answer', () => {
    const { c, ctl } = page();
    c.payForm.patchValue({ reference: ' BK-77 ' });
    c.checkReference();
    ctl.expectOne('/api/v1/billing/payments/reference-check?reference=BK-77').flush({ success: true, timestamp: 'x', data: [{ invoiceNumber: 'LEX-1', amount: 10000, paidOn: '2026-12-01' }] });
    expect(c.refUses()[0].invoiceNumber).toBe('LEX-1');
  });

  it('does not ask for an empty reference', () => {
    const { c, ctl } = page();
    c.payForm.patchValue({ reference: '  ' });
    c.checkReference();
    ctl.expectNone((r) => r.url.includes('reference-check'));
    expect(c.refUses()).toEqual([]);
  });
});

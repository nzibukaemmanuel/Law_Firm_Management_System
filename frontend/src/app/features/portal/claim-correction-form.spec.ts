import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { PaymentClaim, PortalPay } from './portal-pay';

const rejected: PaymentClaim = { id: 'c1', invoiceId: 'i1', invoiceNumber: 'INV-1', amount: 30000, method: 'MOBILE_MONEY', reference: 'MM-1', paidOn: '2026-12-10',
  status: 'REJECTED', rejectReason: 'The reference does not match', createdAt: '2026-12-11T08:00:00Z', receiptName: 'r.pdf', canCorrect: true };

@Component({ imports: [PortalPay], template: `<lx-portal-pay invoiceId="i1" invoiceNumber="INV-1" [balance]="100000" [payable]="true" [claim]="claim" (changed)="changed = changed + 1" />` })
class Host { claim: PaymentClaim | null = rejected; changed = 0; }

function setup(claim: PaymentClaim | null = rejected) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(Host);
  f.componentInstance.claim = claim;
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement, ctl: TestBed.inject(HttpTestingController) };
}
const button = (el: HTMLElement, text: string) => Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes(text)) as HTMLButtonElement | undefined;

describe('Correcting a rejected payment report: form', () => {
  it('still needs a receipt for a brand new report', () => {
    const { f, el, ctl } = setup(null);
    button(el, 'I have paid')!.click();
    f.detectChanges();
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    f.detectChanges();
    ctl.expectNone((r) => r.method === 'POST');
    expect(el.textContent).toContain('Attach a photo or PDF');
  });

  it('shows why a correction was refused and keeps the form open', () => {
    const { f, el, ctl } = setup();
    button(el, 'Correct and send again')!.click();
    f.detectChanges();
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    ctl.expectOne((r) => r.url.endsWith('/correct')).flush({ success: false, error: { code: 'CONFLICT', message: 'You already sent a correction for this payment report' } }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(el.textContent).toContain('already sent a correction');
    expect(el.querySelector('form')).not.toBeNull();
  });
});

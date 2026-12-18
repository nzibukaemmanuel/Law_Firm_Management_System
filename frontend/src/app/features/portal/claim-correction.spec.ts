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

describe('Correcting a rejected payment report', () => {
  it('offers to correct a report the firm could not confirm, with the reason shown', () => {
    const { el } = setup();
    expect(el.textContent).toContain('The reference does not match');
    expect(button(el, 'Correct and send again')).toBeTruthy();
  });

  it('does not offer it once it was corrected', () => {
    expect(button(setup({ ...rejected, canCorrect: false }).el, 'Correct and send again')).toBeUndefined();
  });

  it('does not offer it for a report that is still waiting', () => {
    expect(button(setup({ ...rejected, status: 'WAITING', canCorrect: false }).el, 'Correct and send again')).toBeUndefined();
  });

  it('fills the form from the rejected report and sends the correction without a new receipt', () => {
    const { f, el, ctl } = setup();
    button(el, 'Correct and send again')!.click();
    f.detectChanges();
    expect((el.querySelector('#pc-a-i1') as HTMLInputElement).value).toBe('30000');
    expect((el.querySelector('#pc-d-i1') as HTMLInputElement).value).toBe('2026-12-10');
    expect((el.querySelector('#pc-m-i1') as HTMLSelectElement).value).toBe('MOBILE_MONEY');
    expect((el.querySelector('#pc-r-i1') as HTMLInputElement).value).toBe('MM-1');
    (el.querySelector('#pc-a-i1') as HTMLInputElement).value = '32000';
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = ctl.expectOne((r) => r.url.endsWith('/portal/payment-claims/c1/correct'));
    const form = req.request.body as FormData;
    expect(form.get('amount')).toBe('32000');
    expect(form.get('reference')).toBe('MM-1');
    expect(form.get('receipt')).toBeNull();
    req.flush({ success: true, data: {} });
    f.detectChanges();
    expect(f.componentInstance.changed).toBe(1);
    expect(el.querySelector('form')).toBeNull();
  });
});

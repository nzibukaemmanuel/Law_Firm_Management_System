import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { I18n } from '../../core/i18n/i18n';
import { PaymentClaims } from './payment-claims';
import { PaymentClaim, PortalPay } from './portal-pay';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

@Component({ imports: [PaymentClaims], template: `<lx-payment-claims />` })
class StaffHost {}

@Component({ imports: [PortalPay], template: `<lx-portal-pay invoiceId="i1" invoiceNumber="INV-1" [balance]="50000" [payable]="true" [claim]="claim" />` })
class ClientHost { claim: PaymentClaim | null = null; }

const claim = { id: 'c1', invoiceId: 'i1', invoiceNumber: 'INV-1', clientId: 'cl', clientName: 'Aline Mukamana', amount: 30000, invoiceBalance: 50000,
  method: 'MOBILE_MONEY', reference: 'MM-1', paidOn: '2026-12-15', status: 'WAITING', rejectReason: null, createdAt: '2026-12-16T08:00:00Z', receiptName: 'r.pdf', duplicateReference: true };

describe('payment claims', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] }));
  afterEach(() => TestBed.inject(I18n).set('en'));

  it('shows the client and the finance screens in French and Kinyarwanda', async () => {
    const i18n = TestBed.inject(I18n);
    i18n.set('fr');
    const c = TestBed.createComponent(ClientHost);
    c.componentInstance.claim = { ...claim, status: 'WAITING', createdAt: '2026-12-16T08:00:00Z' } as unknown as PaymentClaim;
    c.detectChanges();
    expect((c.nativeElement as HTMLElement).textContent).toContain('Votre reçu');
    expect((c.nativeElement as HTMLElement).textContent).toContain('payé 30000 RWF');
    i18n.set('rw');
    const f = TestBed.createComponent(StaffHost);
    f.detectChanges();
    TestBed.inject(HttpTestingController).match('/api/v1/portal-requests/payment-claims').forEach((r) => r.flush(env([claim])));
    await f.whenStable(); f.detectChanges();
    expect((f.nativeElement as HTMLElement).textContent).toContain('Reba inyemezabwishyu');
  });

  it('staff see the claim with a duplicate-reference warning and accept it with the amount they confirm', async () => {
    const f = TestBed.createComponent(StaffHost);
    f.detectChanges();
    const ctl = TestBed.inject(HttpTestingController);
    ctl.expectOne('/api/v1/portal-requests/payment-claims').flush(env([claim]));
    await f.whenStable(); f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Aline Mukamana');
    expect(el.textContent).toContain('already used');
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Accept')) as HTMLButtonElement).click();
    f.detectChanges();
    const amount = el.querySelector<HTMLInputElement>('#pq-a-c1')!;
    amount.value = '29500'; amount.dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const req = ctl.expectOne('/api/v1/portal-requests/payment-claims/c1/accept');
    expect(req.request.body).toMatchObject({ amount: 29500, method: 'MOBILE_MONEY', paidOn: '2026-12-15' });
    req.flush(null);
    ctl.expectOne('/api/v1/portal-requests/payment-claims').flush(env([]));
  });

  it('staff must give a reason to reject', async () => {
    const f = TestBed.createComponent(StaffHost);
    f.detectChanges();
    const ctl = TestBed.inject(HttpTestingController);
    ctl.expectOne('/api/v1/portal-requests/payment-claims').flush(env([claim]));
    await f.whenStable(); f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Reject') as HTMLButtonElement).click();
    f.detectChanges();
    (Array.from(el.querySelectorAll('button')).filter((b) => b.textContent?.trim() === 'Reject').pop() as HTMLButtonElement).click();
    f.detectChanges();
    expect(el.textContent).toContain('Give the client a reason.');
    ctl.expectNone('/api/v1/portal-requests/payment-claims/c1/reject');
  });

  it('a client must attach a receipt before sending, and sees a rejection reason', async () => {
    const f = TestBed.createComponent(ClientHost);
    f.componentInstance.claim = { id: 'c1', invoiceId: 'i1', invoiceNumber: 'INV-1', amount: 100, method: 'MOBILE_MONEY', reference: null, paidOn: '2026-12-15', status: 'REJECTED' as const, rejectReason: 'No such deposit', createdAt: '2026-12-16T08:00:00Z', receiptName: 'r.pdf' };
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.textContent).toContain('No such deposit');
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('I have paid')) as HTMLButtonElement).click();
    f.detectChanges();
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    f.detectChanges();
    expect(el.textContent).toContain('Attach a photo or PDF of your receipt.');
    TestBed.inject(HttpTestingController).expectNone('/api/v1/portal/invoices/i1/payment-claims');
  });
});

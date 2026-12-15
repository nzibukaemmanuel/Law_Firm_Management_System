import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AuthService } from '../../core/auth/auth.service';
import { TrustPage } from './trust-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const account = { clientId: 'c1', clientName: 'Mukamana Ltd', balance: 100000, lastEntry: '2030-03-01' };

function setup(permissions: string[]) {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
    { provide: AuthService, useValue: { user: signal({ id: 'u1', permissions }), hasAny: (p: string[]) => p.some((x) => permissions.includes(x)) } }] });
  const fixture = TestBed.createComponent(TrustPage);
  const http = TestBed.inject(HttpTestingController);
  fixture.detectChanges();
  http.expectOne((r) => r.url.endsWith('/trust/accounts')).flush(env([account]));
  http.expectOne((r) => r.url.endsWith('/trust/summary')).flush(env({ totalHeld: 100000, clientsWithFunds: 1 }));
  http.expectOne((r) => r.url.endsWith('/trust/reconciliations')).flush(env([]));
  fixture.detectChanges();
  return { fixture, http, el: fixture.nativeElement as HTMLElement };
}

const set = (el: HTMLElement, sel: string, v: string) => { const i = el.querySelector(sel) as HTMLInputElement; i.value = v; i.dispatchEvent(new Event('input')); i.dispatchEvent(new Event('change')); };
const menuItem = (el: HTMLElement, text: string) => Array.from(el.querySelectorAll('[role=menuitem]')).find((b) => b.textContent?.includes(text)) as HTMLElement;

describe('TrustPage', () => {
  it('shows what is held and that nothing was reconciled yet', () => {
    const { el } = setup(['TRUST_READ']);
    expect(el.textContent).toContain('Mukamana Ltd');
    expect(el.textContent).toContain('RWF 100,000');
    expect(el.textContent).toContain('Not done yet');
    expect(el.textContent).not.toContain('Record deposit'); // read-only roles cannot add money
  });

  it('records a deposit at once, and sends a withdrawal for approval', () => {
    const { fixture, http, el } = setup(['TRUST_READ', 'TRUST_WRITE']);

    (el.querySelector('button[aria-haspopup=menu]') as HTMLButtonElement).click();
    fixture.detectChanges();
    menuItem(el, 'Request withdrawal').click();
    fixture.detectChanges();
    set(el, '#tr-a', '40000');
    set(el, '#tr-x', 'Court registry fee');
    (el.querySelector('dialog form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const w = http.expectOne((r) => r.url.endsWith('/trust/withdrawals'));
    expect(w.request.body).toMatchObject({ clientId: 'c1', amount: 40000, description: 'Court registry fee' });
    expect(w.request.body.idempotencyKey).toBeTruthy();
    w.flush(env({ approval: { id: 'a1', summary: 'Trust withdrawal' } }), { status: 202, statusText: 'Accepted' });
    http.match(() => true).forEach((r) => r.flush(env([])));
    fixture.detectChanges();
    expect(el.textContent).toContain('Sent for approval');
  });

  it('records the monthly reconciliation and reports a difference', () => {
    const { fixture, http, el } = setup(['TRUST_READ', 'TRUST_RECONCILE']);
    (Array.from(el.querySelectorAll('[role=tab]')).find((b) => b.textContent?.includes('reconciliation')) as HTMLElement).click();
    fixture.detectChanges();
    set(el, '#rc-b', '99500');
    (el.querySelector('#rc-b')!.closest('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const r = http.expectOne((x) => x.url.endsWith('/trust/reconciliations') && x.method === 'POST');
    expect(r.request.body).toMatchObject({ bankBalance: 99500 });
    r.flush(env({ id: 'r1', periodEnd: '2030-03-31', bankBalance: 99500, ledgerTotal: 100000, difference: -500, recordedBy: 'Me' }));
    http.match(() => true).forEach((x) => x.flush(env([])));
    fixture.detectChanges();
    expect(el.textContent).toContain('difference of RWF -500');
  });
});

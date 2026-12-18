import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AuthService } from '../../core/auth/auth.service';
import { TrustPage } from './trust-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

describe('Trust page PDF downloads', () => {
  function setup() {
    URL.createObjectURL = () => 'blob:x';
    URL.revokeObjectURL = () => undefined;
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
      { provide: AuthService, useValue: { user: signal({ id: 'u1', permissions: ['TRUST_READ'] }), hasAny: (p: string[]) => p.includes('TRUST_READ') } }] });
    const f = TestBed.createComponent(TrustPage);
    const http = TestBed.inject(HttpTestingController);
    f.detectChanges();
    http.expectOne((r) => r.url.endsWith('/trust/accounts')).flush(env([]));
    http.expectOne((r) => r.url.endsWith('/trust/summary')).flush(env({ totalHeld: 0, clientsWithFunds: 0 }));
    http.expectOne((r) => r.url.endsWith('/trust/reconciliations')).flush(env([]));
    f.detectChanges();
    return { f, http, c: f.componentInstance as any, el: f.nativeElement as HTMLElement };
  }

  it('offers the balances and reconciliations as PDF and downloads them', () => {
    const { http, c, el } = setup();
    expect(el.textContent).toContain('Balances (PDF)');
    expect(el.textContent).toContain('Reconciliations (PDF)');
    c.pdf('/trust/accounts.pdf', 'trust-balances.pdf');
    expect(c.downloading()).toBe(true);
    http.expectOne((r) => r.url.endsWith('/trust/accounts.pdf')).flush(new Blob(['%PDF']));
    expect(c.downloading()).toBe(false);
  });

  it('shows why a download failed and lets the user try again', () => {
    const { http, c } = setup();
    c.pdf('/trust/accounts/c1/ledger.pdf', 'trust-ledger.pdf');
    http.expectOne((r) => r.url.endsWith('/ledger.pdf')).flush(new Blob(['x']), { status: 403, statusText: 'Forbidden' });
    expect(c.downloading()).toBe(false);
    expect(c.error()).toBeTruthy();
  });
});

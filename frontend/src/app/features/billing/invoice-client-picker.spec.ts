import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { vi } from 'vitest';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const pg = (items: unknown[]) => ({ items, page: 0, size: 20, totalElements: items.length, totalPages: 1 });
const clients = [
  { id: 'c1', reference: 'CL-1', displayName: 'Acme Ltd', type: 'CORPORATE', status: 'ACTIVE', createdAt: 'x' },
  { id: 'c2', reference: 'CL-2', displayName: 'Jean Uwimana', type: 'INDIVIDUAL', status: 'ACTIVE', createdAt: 'x' },
];

function open() {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: () => true } }] });
  const f = TestBed.createComponent(BillingPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([])));
  const c = f.componentInstance as unknown as { openInvoice(): void };
  c.openInvoice();
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}

describe('New invoice: client search', () => {
  afterEach(() => vi.useRealTimers());

  it('opens in a wide dialog with a search box and the first clients listed', () => {
    const { f, ctl, el } = open();
    ctl.expectOne('/api/v1/clients?size=20').flush(env(pg(clients)));
    f.detectChanges();
    expect(el.querySelector('dialog')?.className).toContain('max-w-5xl');
    expect(el.querySelector('#iv-cs')).not.toBeNull();
    expect(Array.from(el.querySelectorAll('[role=option]')).map((o) => (o.textContent ?? '').trim())).toEqual(['Acme Ltd (CL-1)', 'Jean Uwimana (CL-2)']);
  });

  it('searches the server shortly after typing stops', () => {
    vi.useFakeTimers();
    const { f, ctl, el } = open();
    ctl.expectOne('/api/v1/clients?size=20').flush(env(pg(clients)));
    f.detectChanges();
    const box = el.querySelector('#iv-cs') as HTMLInputElement;
    box.value = 'uwi';
    box.dispatchEvent(new Event('input'));
    ctl.expectNone((r) => r.url.includes('q=uwi'));
    vi.advanceTimersByTime(300);
    ctl.expectOne('/api/v1/clients?size=20&q=uwi').flush(env(pg([clients[1]])));
    f.detectChanges();
    expect(el.querySelectorAll('[role=option]').length).toBe(1);
  });

  it('picking a client shows it, loads only that client\'s matters, and Change client goes back to the search', () => {
    const { f, ctl, el } = open();
    ctl.expectOne('/api/v1/clients?size=20').flush(env(pg(clients)));
    f.detectChanges();
    (el.querySelectorAll('[role=option]')[0] as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/matters?size=100&client=c1').flush(env(pg([{ id: 'm1', reference: 'MT-1', title: 'Lease', clientId: 'c1', status: 'OPEN', priority: 'NORMAL' }])));
    f.detectChanges();
    expect(el.textContent).toContain('Acme Ltd (CL-1)');
    expect(el.querySelector('#iv-cs')).toBeNull();
    expect(Array.from(el.querySelectorAll('#iv-m option')).map((o) => (o.textContent ?? '').trim())).toEqual(['No matter - the client in general', 'MT-1 - Lease']);
    const change = Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Change client')) as HTMLButtonElement;
    change.click();
    f.detectChanges();
    expect(el.querySelector('#iv-cs')).not.toBeNull();
  });
});

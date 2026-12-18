import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const pg = (items: unknown[]) => ({ items, page: 0, size: 10, totalElements: items.length, totalPages: 1 });
const row = { id: 'i1', invoiceNumber: 'LEX-2026-0001', matterId: 'm', matterReference: 'MT-1', clientName: 'Acme', status: 'PARTIALLY_PAID', total: 100000, paidAmount: 40000, balance: 60000, overdue: false };

function open(summary: Record<string, number>) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: () => true } }] });
  const f = TestBed.createComponent(BillingPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([row])));
  ctl.expectOne('/api/v1/billing/summary').flush(env({ outstanding: 60000, overdue: 0, collectedThisMonth: 40000, draftCount: 0, issuedCount: 1, ...summary }));
  f.detectChanges();
  return f.nativeElement as HTMLElement;
}

describe('Billing totals', () => {
  it('lists what each invoice has paid beside its total and balance', () => {
    const el = open({ withheldThisMonth: 0, creditedThisMonth: 0 });
    const heads = Array.from(el.querySelectorAll('thead th')).map((t) => t.textContent?.trim());
    expect(heads.slice(2, 5)).toEqual(['Total', 'Paid', 'Balance']);
    expect(el.querySelector('tbody tr')?.textContent).toContain('RWF 40,000');
  });

  it('shows tax withheld and credit notes apart from cash', () => {
    const el = open({ withheldThisMonth: 5000, creditedThisMonth: 12000 });
    const note = el.querySelector('[data-testid="non-cash"]')?.textContent ?? '';
    expect(note).toContain('RWF 5,000');
    expect(note).toContain('RWF 12,000');
  });

  it('hides the note when nothing was settled without cash', () => {
    const el = open({ withheldThisMonth: 0, creditedThisMonth: 0 });
    expect(el.querySelector('[data-testid="non-cash"]')).toBeNull();
  });
});

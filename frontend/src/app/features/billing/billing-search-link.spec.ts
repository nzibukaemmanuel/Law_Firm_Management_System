import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ActivatedRoute, convertToParamMap, provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const summary = { id: 'i7', invoiceNumber: 'LEX-2026-0007', matterId: 'm', matterReference: 'MT-1', clientName: 'Acme', status: 'ISSUED', total: 1000, paidAmount: 0, balance: 1000, overdue: false };

describe('Billing page opened from a search link', () => {
  it('opens the invoice named in ?invoice=', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
      { provide: AuthService, useValue: { hasAny: () => false } },
      { provide: ActivatedRoute, useValue: { snapshot: { queryParamMap: convertToParamMap({ invoice: 'i7' }) } } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(BillingPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env({ items: [summary], page: 0, size: 10, totalElements: 1, totalPages: 1 }));
    ctl.expectOne('/api/v1/billing/invoices/i7').flush(env({ summary, taxRate: 0, subtotal: 1000, taxAmount: 0, items: [], payments: [], canIssue: false, canVoid: false, canRecordPayment: false }));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('LEX-2026-0007');
    expect(f.nativeElement.querySelector('dialog, lx-modal')).not.toBeNull();
  });
});

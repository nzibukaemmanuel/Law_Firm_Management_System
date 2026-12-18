import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { vi } from 'vitest';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const pg = (items: unknown[], total = items.length, page = 0) => ({ items, page, size: 10, totalElements: total, totalPages: Math.max(1, Math.ceil(total / 10)) });
const summary = { id: 'i1', invoiceNumber: 'LEX-2026-0001', matterId: 'm', matterReference: 'MT-1', clientName: 'Acme', status: 'ISSUED', total: 118000, paidAmount: 0, balance: 118000, overdue: false };
const detail = { summary, taxRate: 18, subtotal: 100000, taxAmount: 18000, items: [{ lineNo: 1, description: 'Fee', quantity: 1, unitAmount: 100000, amount: 100000 }], payments: [], canIssue: false, canVoid: false, canRecordPayment: true, canCredit: true, canRefund: false };

describe('BillingPage', () => {
  beforeEach(() => { HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); }; });

  it('lists invoices with formatted amounts', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(BillingPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([summary])));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('LEX-2026-0001');
    expect(f.nativeElement.textContent).toContain('RWF 118,000');
  });

  it('records withholding tax with its certificate and issues a credit note', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(BillingPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([summary])));
    f.detectChanges();
    (f.nativeElement.querySelector('tbody tr') as HTMLElement).click();
    ctl.expectOne('/api/v1/billing/invoices/i1').flush(env(detail));
    f.detectChanges();
    (f.nativeElement.querySelector('#py-open') as HTMLElement).click();
    f.detectChanges();
    const el: HTMLElement = f.nativeElement;
    const set = (id: string, v: string) => { const i = el.querySelector(id) as HTMLInputElement; i.value = v; i.dispatchEvent(new Event('input')); };

    set('#py-a', '100000');
    set('#py-w', '18000');
    set('#py-r', 'BK-2026-001');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    ctl.expectNone('/api/v1/billing/invoices/i1/payments'); // a certificate number is required
    f.detectChanges();
    expect(el.textContent).toContain('certificate number');
    set('#py-c', 'RRA-2026-001');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const pay = ctl.expectOne('/api/v1/billing/invoices/i1/payments');
    expect(pay.request.body).toMatchObject({ amount: 100000, withheldAmount: 18000, whtCertificate: 'RRA-2026-001' });
    pay.flush({ success: false, timestamp: 'x', error: { code: 'X', message: 'no' } }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();

    const open = Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Issue credit note')) as HTMLButtonElement;
    open.click();
    f.detectChanges();
    set('#cn-a', '5000');
    set('#cn-r', 'Fee reduced');
    (el.querySelector('#cn-a')!.closest('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const cn = ctl.expectOne('/api/v1/billing/invoices/i1/credit-notes');
    expect(cn.request.body).toEqual({ amount: 5000, reason: 'Fee reduced' });
    cn.flush(env({ approval: { id: 'a1', summary: 'Credit note' } }));
    f.detectChanges();
    expect(el.textContent).toContain('Sent for approval');
    ctl.match(() => true);
  });

  it('reuses the same idempotency key when a failed payment is retried', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(BillingPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([summary])));
    f.detectChanges();
    (f.nativeElement.querySelector('tbody tr') as HTMLElement).click();
    ctl.expectOne('/api/v1/billing/invoices/i1').flush(env(detail));
    f.detectChanges();
    (f.nativeElement.querySelector('#py-open') as HTMLElement).click();
    f.detectChanges();

    const submit = () => (f.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const ref = f.nativeElement.querySelector('#py-r') as HTMLInputElement;
    ref.value = 'MM-2026-001';
    ref.dispatchEvent(new Event('input'));
    submit();
    const first = ctl.expectOne('/api/v1/billing/invoices/i1/payments');
    expect(first.request.body.amount).toBe(118000);
    first.flush({ success: false, timestamp: 'x', error: { code: 'X', message: 'timeout' } }, { status: 504, statusText: 'Gateway Timeout' });
    f.detectChanges();
    submit();
    const second = ctl.expectOne('/api/v1/billing/invoices/i1/payments');
    expect(second.request.body.idempotencyKey).toBe(first.request.body.idempotencyKey);
    second.flush(env({ ...detail, summary: { ...summary, status: 'PAID', paidAmount: 118000, balance: 0 }, canRecordPayment: false }));
    ctl.match(() => true);
  });

  it('asks the server for the next page, a status, and a search', () => {
    vi.useFakeTimers();
    try {
      TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
      const ctl = TestBed.inject(HttpTestingController);
      const f = TestBed.createComponent(BillingPage);
      f.detectChanges();
      ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([summary], 42)));
      f.detectChanges();
      expect(f.nativeElement.textContent).toContain('1-10 of 42');

      (f.nativeElement.querySelector('button[aria-label="Next page"]') as HTMLElement).click();
      ctl.expectOne('/api/v1/billing/invoices/page?page=1&size=10').flush(env(pg([summary], 42, 1)));

      const sel = f.nativeElement.querySelector('#bl-st') as HTMLSelectElement;
      sel.value = 'ISSUED';
      sel.dispatchEvent(new Event('change'));
      ctl.expectOne('/api/v1/billing/invoices/page?status=ISSUED&page=0&size=10').flush(env(pg([summary], 1)));

      const box = f.nativeElement.querySelector('lx-table-search input') as HTMLInputElement;
      for (const text of ['ac', 'acme']) { box.value = text; box.dispatchEvent(new Event('input')); vi.advanceTimersByTime(100); }
      ctl.expectNone((r) => r.urlWithParams.includes('q='));
      vi.advanceTimersByTime(300);
      ctl.expectOne('/api/v1/billing/invoices/page?status=ISSUED&page=0&size=10&q=acme').flush(env(pg([summary], 1)));
    } finally { vi.useRealTimers(); }
  });

  it('puts the search box in the filter row beside Status', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(BillingPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([])));
    f.detectChanges();
    const row = (f.nativeElement.querySelector('#bl-st') as HTMLElement).parentElement as HTMLElement;
    expect(row.querySelector('lx-table-search')).not.toBeNull();
  });
});

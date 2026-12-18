import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const pg = (items: unknown[]) => ({ items, page: 0, size: 20, totalElements: items.length, totalPages: 1 });

const draft = (entryLineCount: number) => ({
  summary: { id: 'i1', clientId: 'c1', matterId: entryLineCount ? 'm1' : null, matterReference: entryLineCount ? 'MT-1' : null, clientName: 'Acme Ltd', status: 'DRAFT', total: 0, paidAmount: 0, balance: 0, overdue: false, dueDate: '2027-01-15' },
  taxRate: 18, subtotal: 0, taxAmount: 0, notes: 'Keep me', canIssue: true, canVoid: true, canRecordPayment: false, entryLineCount,
  items: [
    ...(entryLineCount ? [{ lineNo: 1, description: '2026-12-01 Drafting', quantity: 2, unitAmount: 40000, amount: 80000 }] : []),
    { lineNo: entryLineCount + 1, description: 'Fixed fee', quantity: 1, unitAmount: 100000, amount: 100000 },
    { lineNo: entryLineCount + 2, description: 'Filing', quantity: 2, unitAmount: 50000, amount: 100000 },
  ], payments: [], creditNotes: [], refunds: [],
});

type Page = { openEdit(d: unknown): void; setLine(i: number, f: string, v: string | number): void; addLine(): void; removeLine(i: number): void;
  createInvoice(): void; invTotals(): Record<string, number | boolean>; invForm: { patchValue(v: object): void } };

function setup() {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: () => true } }] });
  const f = TestBed.createComponent(BillingPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg([])));
  return { f, ctl, c: f.componentInstance as unknown as Page, el: f.nativeElement as HTMLElement };
}

describe('Edit a draft invoice', () => {
  it('opens the draft with its own lines in the form and saves them with a PUT', () => {
    const { f, ctl, c, el } = setup();
    c.openEdit(draft(0));
    ctl.expectOne('/api/v1/matters?size=100&client=c1').flush(env(pg([])));
    ctl.expectOne('/api/v1/clients?size=20').flush(env(pg([])));
    f.detectChanges();
    expect(el.querySelector('h2')?.textContent ?? el.textContent).toContain('Edit invoice');
    expect((el.querySelector('#iv-t') as HTMLInputElement).value).toBe('18');
    expect(el.querySelectorAll('input[aria-label^="Description of line"]').length).toBe(2);
    expect(el.textContent).toContain('Save changes');
    expect(el.querySelector('#iv-paid')).toBeNull(); // payments are not taken while editing
    c.setLine(0, 'unit', 120000);
    c.invForm.patchValue({ taxRate: 10 });
    expect(c.invTotals()).toMatchObject({ subtotal: 220000, tax: 22000, total: 242000 });
    c.createInvoice();
    const put = ctl.expectOne((r) => r.method === 'PUT' && r.url === '/api/v1/billing/invoices/i1');
    expect(put.request.body).toMatchObject({ clientId: 'c1', matterId: null, taxRate: 10, notes: 'Keep me',
      items: [{ description: 'Fixed fee', quantity: 1, unitAmount: 120000 }, { description: 'Filing', quantity: 2, unitAmount: 50000 }] });
  });

  it('keeps billed time and expenses fixed and locks the client', () => {
    const { f, ctl, c, el } = setup();
    c.openEdit(draft(1));
    ctl.expectOne('/api/v1/matters?size=100&client=c1').flush(env(pg([])));
    ctl.match((r) => r.url.includes('/billing/')).forEach((r) => r.flush(env([])));
    ctl.expectOne('/api/v1/clients?size=20').flush(env(pg([])));
    f.detectChanges();
    expect(el.textContent).toContain('2026-12-01 Drafting');
    expect(el.textContent).not.toContain('Change client');
    expect(c.invTotals()).toMatchObject({ subtotal: 280000 }); // 80,000 billed + 100,000 + 100,000
    c.createInvoice();
    const put = ctl.expectOne((r) => r.method === 'PUT');
    expect((put.request.body as { items: unknown[] }).items.length).toBe(2); // only the manual lines are sent
    expect(put.request.body).toMatchObject({ matterId: 'm1' });
  });

  it('adds and removes lines', () => {
    const { f, ctl, c, el } = setup();
    c.openEdit(draft(0));
    ctl.expectOne('/api/v1/matters?size=100&client=c1').flush(env(pg([])));
    ctl.expectOne('/api/v1/clients?size=20').flush(env(pg([])));
    c.addLine();
    f.detectChanges();
    expect(el.querySelectorAll('input[aria-label^="Description of line"]').length).toBe(3);
    c.removeLine(2); c.removeLine(1);
    f.detectChanges();
    expect(el.querySelectorAll('input[aria-label^="Description of line"]').length).toBe(1);
    expect(el.querySelector('button[aria-label^="Remove line"]')).toBeNull(); // the last line cannot be removed
  });
});

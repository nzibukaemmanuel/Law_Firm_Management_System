import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const inv = (status: string, extra: object = {}) => ({ id: 'i-' + status, invoiceNumber: status === 'DRAFT' ? undefined : 'LEX-2026-0001', matterId: 'm1', clientId: 'c1', matterReference: 'MT-1',
  clientName: 'Acme', status, total: 118000, paidAmount: 0, balance: 118000, overdue: false, ...extra });

function setup(invoices: unknown[], perms = ['BILLING_WRITE', 'PAYMENT_RECORD']) {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: (c: string[]) => c.some((x) => perms.includes(x)) } }] });
  const f = TestBed.createComponent(BillingPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/billing/invoices').flush(env(invoices));
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}
const menuLabels = (f: { detectChanges(): void }, el: HTMLElement) => {
  (el.querySelector('button[aria-haspopup=menu]') as HTMLButtonElement).click();
  f.detectChanges();
  return Array.from(el.querySelectorAll('[role=menuitem]')).map((b) => (b.textContent ?? '').trim());
};

describe('Invoice row menu', () => {
  it('offers payment, credit note, PDF and void on an issued invoice', () => {
    const { f, el } = setup([inv('ISSUED')]);
    const l = menuLabels(f, el);
    expect(l).toEqual(['View invoice', 'Record payment', 'Download PDF', 'Issue credit note', 'Open matter', 'Open client', 'Copy invoice number', 'Void invoice']);
  });

  it('offers only issuing and voiding on a draft (no PDF, no number to copy)', () => {
    const { f, el } = setup([inv('DRAFT')]);
    expect(menuLabels(f, el)).toEqual(['View invoice', 'Issue invoice', 'Open matter', 'Open client', 'Void invoice']);
  });

  it('keeps a voided invoice to view, PDF and links', () => {
    const { f, el } = setup([inv('VOID')]);
    expect(menuLabels(f, el)).toEqual(['View invoice', 'Download PDF', 'Open matter', 'Open client', 'Copy invoice number']);
  });

  it('offers a refund on a paid invoice and hides money actions from people who cannot record payments', () => {
    const paid = setup([inv('PAID', { balance: 0, paidAmount: 118000 })]);
    expect(menuLabels(paid.f, paid.el)).toContain('Record refund');
    TestBed.resetTestingModule();
    const readOnly = setup([inv('ISSUED')], []);
    const l = menuLabels(readOnly.f, readOnly.el);
    expect(l).toEqual(['View invoice', 'Download PDF', 'Open matter', 'Open client', 'Copy invoice number']);
  });

  it('asks the server for the PDF', () => {
    const { f, ctl, el } = setup([inv('ISSUED')]);
    menuLabels(f, el);
    URL.createObjectURL = () => 'blob:x';
    URL.revokeObjectURL = () => undefined;
    (Array.from(el.querySelectorAll('[role=menuitem]')).find((b) => b.textContent?.includes('Download PDF')) as HTMLElement).click();
    ctl.expectOne((r) => r.url.endsWith('/billing/invoices/i-ISSUED/pdf')).flush(new Blob(['%PDF']));
  });

  it('opens the details and says so when the chosen action is not possible', () => {
    const { f, ctl, el } = setup([inv('ISSUED')]);
    menuLabels(f, el);
    (Array.from(el.querySelectorAll('[role=menuitem]')).find((b) => b.textContent?.includes('Record payment')) as HTMLElement).click();
    const d = { summary: inv('ISSUED'), taxRate: 18, subtotal: 100000, taxAmount: 18000, items: [], payments: [], canIssue: false, canVoid: false, canRecordPayment: false, canCredit: false, canRefund: false };
    ctl.expectOne('/api/v1/billing/invoices/i-ISSUED').flush(env(d));
    f.detectChanges();
    expect(el.textContent).toContain('This invoice cannot take a payment.');
  });
});

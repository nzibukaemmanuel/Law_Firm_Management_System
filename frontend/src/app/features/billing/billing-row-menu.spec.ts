import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const pg = (items: unknown[], total = items.length, page = 0) => ({ items, page, size: 10, totalElements: total, totalPages: Math.max(1, Math.ceil(total / 10)) });
const inv = (status: string, extra: object = {}) => ({ id: 'i-' + status, invoiceNumber: status === 'DRAFT' ? undefined : 'LEX-2026-0001', matterId: 'm1', clientId: 'c1', matterReference: 'MT-1',
  clientName: 'Acme', status, total: 118000, paidAmount: 0, balance: 118000, overdue: false, ...extra });

function setup(invoices: unknown[], perms = ['BILLING_WRITE', 'PAYMENT_RECORD']) {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: (c: string[]) => c.some((x) => perms.includes(x)) } }] });
  const f = TestBed.createComponent(BillingPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/billing/invoices/page?page=0&size=10').flush(env(pg(invoices)));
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

  it('shows a visible Record payment button on rows that still owe money, for people who may record it', () => {
    const { el } = setup([inv('ISSUED'), inv('PARTIALLY_PAID', { id: 'i-part' }), inv('DRAFT'), inv('PAID', { id: 'i-paid', balance: 0 }), inv('VOID')]);
    const buttons = Array.from(el.querySelectorAll('button[data-pay]')).map((b) => b.getAttribute('data-pay'));
    expect(buttons).toEqual(['i-ISSUED', 'i-part']);
    TestBed.resetTestingModule();
    const noPay = setup([inv('ISSUED')], ['BILLING_WRITE']);
    expect(noPay.el.querySelector('button[data-pay]')).toBeNull();
  });

  it('opens the payment form from the visible button', () => {
    const { f, ctl, el } = setup([inv('ISSUED')]);
    (el.querySelector('button[data-pay]') as HTMLButtonElement).click();
    f.detectChanges();
    const req = ctl.expectOne((r) => r.url === '/api/v1/billing/invoices/i-ISSUED');
    expect(req.request.method).toBe('GET');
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

describe('Void reasons', () => {
  const detail = (s: object) => ({ summary: s, taxRate: 18, subtotal: 1, taxAmount: 0, items: [], payments: [], canIssue: false, canVoid: true, canRecordPayment: false, canCredit: false, canRefund: false });

  function open(ctl: HttpTestingController, f: { detectChanges(): void }, el: HTMLElement) {
    menuLabels(f, el);
    (Array.from(el.querySelectorAll('[role=menuitem]')).find((b) => b.textContent?.includes('Void invoice')) as HTMLElement).click();
    ctl.expectOne('/api/v1/billing/invoices/i-ISSUED').flush(env(detail(inv('ISSUED'))));
    f.detectChanges();
  }
  const pick = (el: HTMLElement, value: string) => { const s = el.querySelector('#vd-r') as HTMLSelectElement; s.value = value; s.dispatchEvent(new Event('change')); };
  const voidNow = (el: HTMLElement) => (Array.from(el.querySelectorAll('button[type=submit]')).find((b) => b.textContent?.includes('Save')) as HTMLElement).click();

  it('offers a list of reasons and needs one before voiding', () => {
    const { f, ctl, el } = setup([inv('ISSUED')]);
    open(ctl, f, el);
    const options = Array.from(el.querySelectorAll('#vd-r option')).map((o) => o.textContent?.trim());
    expect(options).toContain('Duplicate invoice');
    expect(options).toContain('Issued to the wrong client or billing entity');
    expect(options.length).toBeGreaterThan(12);
    voidNow(el);
    f.detectChanges();
    ctl.expectNone((r) => r.url.endsWith('/void'));
    expect(el.textContent).toContain('Choose a reason for voiding.');
  });

  it('sends the chosen reason with its details, and needs details for Other', () => {
    const { f, ctl, el } = setup([inv('ISSUED')]);
    open(ctl, f, el);
    pick(el, 'Other (describe below)');
    f.detectChanges();
    voidNow(el);
    f.detectChanges();
    expect(el.textContent).toContain('Describe the reason for voiding.');

    pick(el, 'Duplicate invoice');
    const d = el.querySelector('#vd-d') as HTMLInputElement;
    d.value = 'same as LEX-2026-0003';
    d.dispatchEvent(new Event('input'));
    voidNow(el);
    expect(ctl.expectOne((r) => r.url.endsWith('/void')).request.body).toEqual({ reason: 'Duplicate invoice: same as LEX-2026-0003' });
  });

  it('opens in its own dialog from the details, and Cancel closes it without voiding', () => {
    const { f, ctl, el } = setup([inv('ISSUED')]);
    menuLabels(f, el);
    (Array.from(el.querySelectorAll('[role=menuitem]')).find((b) => b.textContent?.includes('View invoice')) as HTMLElement).click();
    ctl.expectOne('/api/v1/billing/invoices/i-ISSUED').flush(env(detail(inv('ISSUED'))));
    f.detectChanges();
    expect(el.querySelector('#vd-r')).toBeNull(); // nothing inline any more
    (el.querySelector('#vd-open') as HTMLElement).click();
    f.detectChanges();
    expect(el.querySelectorAll('dialog').length).toBe(2);
    expect(el.querySelector('#vd-r')).not.toBeNull();
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Cancel') as HTMLElement).click();
    f.detectChanges();
    expect(el.querySelector('#vd-r')).toBeNull();
    ctl.expectNone((r) => r.url.endsWith('/void'));
  });
});

describe('Payment dialog', () => {
  it('opens from the row menu with the balance filled in, including the tax withheld fields, and Cancel closes it', () => {
    const { f, ctl, el } = setup([inv('ISSUED')]);
    menuLabels(f, el);
    (Array.from(el.querySelectorAll('[role=menuitem]')).find((b) => b.textContent?.includes('Record payment')) as HTMLElement).click();
    const d = { summary: inv('ISSUED'), taxRate: 18, subtotal: 1, taxAmount: 0, items: [], payments: [], canIssue: false, canVoid: false, canRecordPayment: true, canCredit: false, canRefund: false };
    ctl.expectOne('/api/v1/billing/invoices/i-ISSUED').flush(env(d));
    f.detectChanges();
    expect(el.querySelectorAll('dialog').length).toBe(2);
    expect((el.querySelector('#py-a') as HTMLInputElement).value).toBe('118000');
    expect(el.querySelector('#py-w')).not.toBeNull();
    expect(el.querySelector('#py-c')).not.toBeNull();
    expect(el.querySelector('#py-w')?.closest('dialog')?.textContent).toContain('Record payment');
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Cancel') as HTMLElement).click();
    f.detectChanges();
    expect(el.querySelector('#py-a')).toBeNull();
  });
});

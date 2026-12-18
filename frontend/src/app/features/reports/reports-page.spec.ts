import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { ReportsPage } from './reports-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

describe('ReportsPage', () => {
  it('offers only the reports the user may open and formats finance in francs', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
      { provide: AuthService, useValue: { hasAny: (c: string[]) => c.includes('REPORT_FINANCE') } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(ReportsPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/reports/finance').flush(env({ title: 'Finance', sections: [
      { heading: 'Receivables ageing', columns: ['Bucket', 'Invoices', 'Balance'], rows: [{ label: 'Not yet due', a: 2, b: 118000 }] }] }));
    f.detectChanges();
    const text = f.nativeElement.textContent as string;
    expect(text).toContain('Finance');
    expect(text).not.toContain('Operations');
    expect(text).toContain('RWF 118,000');
    ctl.verify();
  });

  it('shows tax withheld in francs and the number of payments as a plain count', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
      { provide: AuthService, useValue: { hasAny: (c: string[]) => c.includes('REPORT_FINANCE') } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(ReportsPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/reports/finance').flush(env({ title: 'Finance', sections: [
      { heading: 'Tax withheld by client, this year', columns: ['Client', 'Payments', 'Tax withheld'], rows: [{ label: 'Acme Ltd', a: 3, b: 45000 }] }] }));
    f.detectChanges();
    const text = f.nativeElement.textContent as string;
    expect(text).toContain('Acme Ltd');
    expect(text).toContain('RWF 45,000');
    expect(text).not.toContain('RWF 3');
    ctl.verify();
  });

  it('lists the tax withheld tables as their own tabs after the existing finance tables', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
      { provide: AuthService, useValue: { hasAny: (c: string[]) => c.includes('REPORT_FINANCE') } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(ReportsPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/reports/finance').flush(env({ title: 'Finance', sections: [
      { heading: 'Receivables ageing', columns: ['Bucket', 'Invoices', 'Balance'], rows: [] },
      { heading: 'Tax withheld by clients and credit notes, by month', columns: ['Month', 'Tax withheld', 'Credit notes'], rows: [{ label: '2026-12', a: 5000, b: 12000 }] }] }));
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const tabs = Array.from(el.querySelectorAll('[aria-label="Report tables"] [role=tab]')) as HTMLButtonElement[];
    expect(tabs.map((t) => t.textContent!.trim())).toEqual(['Receivables ageing', 'Tax withheld by clients and credit notes, by month']);
    tabs[1].click();
    f.detectChanges();
    expect(el.textContent).toContain('RWF 5,000');
    expect(el.textContent).toContain('RWF 12,000');
    ctl.verify();
  });

  it('shows one table at a time as tabs and exports in three formats', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
      { provide: AuthService, useValue: { hasAny: (c: string[]) => c.includes('REPORT_OPERATIONS') } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(ReportsPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/reports/operations').flush(env({ title: 'Operations', sections: [
      { heading: 'Matters by status', columns: ['Status', 'Matters', ''], rows: [{ label: 'ACTIVE', a: 8, b: 0 }] },
      { heading: 'Open matters by age', columns: ['Age', 'Matters', ''], rows: [{ label: '0-30 days', a: 10, b: 0 }] }] }));
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const tabs = Array.from(el.querySelectorAll('[aria-label="Report tables"] [role=tab]')) as HTMLButtonElement[];
    expect(tabs.map((t) => t.textContent!.trim())).toEqual(['Matters by status', 'Open matters by age']);
    expect(el.querySelectorAll('table').length).toBe(1);
    expect(el.textContent).toContain('ACTIVE');
    expect(el.textContent).not.toContain('0-30 days');

    tabs[1].click();
    f.detectChanges();
    expect(el.querySelectorAll('table').length).toBe(1);
    expect(el.textContent).toContain('0-30 days');
    expect(tabs[1].getAttribute('aria-selected')).toBe('true');

    (el.querySelector('button[aria-label="Export report"]') as HTMLButtonElement).click();
    f.detectChanges();
    const items = Array.from(el.querySelectorAll('[role=menuitem]')) as HTMLElement[];
    expect(items.map((i) => i.textContent!.trim())).toEqual(['Excel (.xlsx)', 'PDF (.pdf)', 'CSV (.csv)']);
    items[1].click();
    ctl.expectOne('/api/v1/reports/operations.pdf').flush(new Blob(['%PDF']));
    ctl.verify();
  });
});

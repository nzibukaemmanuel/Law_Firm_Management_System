import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../../core/auth/auth.service';
import { ReportsPage } from './reports-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

describe('ReportsPage', () => {
  it('offers only the reports the user may open and formats finance in francs', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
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
});

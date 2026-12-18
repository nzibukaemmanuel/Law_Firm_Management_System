import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { DashboardPage } from './dashboard';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

function open(workload: unknown[]) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: (c: string[]) => c.includes('DASHBOARD_VIEW'), user: () => ({ fullName: 'Marie Partner' }) } }] });
  const f = TestBed.createComponent(DashboardPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/dashboard').flush(env({ firmWide: true, workload, recentActivity: [],
    matters: { total: 2, open: 2, openedLast30Days: 1, byStatus: [], byCategory: [] } }));
  f.detectChanges();
  return f.nativeElement as HTMLElement;
}

describe('Team workload table', () => {
  it('shows tasks, overdue tasks and coming deadlines per lawyer, and marks overdue ones', () => {
    const el = open([
      { userId: 'u1', name: 'Ann Uwase', leadMatters: 2, supportingMatters: 1, openTasks: 5, overdueTasks: 2, upcomingDeadlines: 3 },
      { userId: 'u2', name: 'Ben Mugisha', leadMatters: 1, supportingMatters: 0, openTasks: 1, overdueTasks: 0, upcomingDeadlines: 0 },
    ]);
    const rows = Array.from(el.querySelectorAll('[data-testid="workload-table"] tbody tr'));
    expect(rows.length).toBe(2);
    const cells = Array.from(rows[0].querySelectorAll('td')).map((c) => c.textContent?.trim());
    expect(cells).toEqual(['Ann Uwase', '3', '5', '2', '3']);
    expect(rows[0].querySelectorAll('td')[3].className).toContain('text-danger');
    expect(rows[1].querySelectorAll('td')[3].className).not.toContain('text-danger');
  });

  it('treats a missing figure from an older server as zero', () => {
    const el = open([{ userId: 'u1', name: 'Ann Uwase', leadMatters: 1, supportingMatters: 0 }]);
    const cells = Array.from(el.querySelectorAll('[data-testid="workload-table"] tbody td')).map((c) => c.textContent?.trim());
    expect(cells).toEqual(['Ann Uwase', '1', '0', '0', '0']);
  });
});

import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { ScheduledReportsPage } from './scheduled-reports-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const sched = { id: 's1', name: 'Monthly finance', kind: 'finance', format: 'xlsx', frequency: 'MONTHLY', dayOfWeek: null, dayOfMonth: 3, active: true,
  nextRunAt: '2030-04-03T04:00:00Z', lastRunAt: null, lastError: null, createdBy: 'Aline', canManage: true };

function setup(schedules: unknown[] = [sched]) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
  const fixture = TestBed.createComponent(ScheduledReportsPage);
  const http = TestBed.inject(HttpTestingController);
  fixture.detectChanges();
  http.expectOne((r) => r.url.endsWith('/reports/schedules')).flush(env(schedules));
  http.expectOne((r) => r.url.endsWith('/reports/schedules/files')).flush(env([]));
  fixture.detectChanges();
  return { fixture, http, el: fixture.nativeElement as HTMLElement };
}

describe('ScheduledReportsPage', () => {
  it('describes when each schedule runs and says nothing is emailed', () => {
    const { el } = setup();
    expect(el.textContent).toContain('Monthly finance');
    expect(el.textContent).toContain('Day 3 of each month at 06:00');
    expect(el.textContent).toContain('Nothing is emailed');
  });

  it('needs a name, then adds a weekly schedule', () => {
    const { fixture, http, el } = setup([]);
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    fixture.detectChanges();
    http.expectNone((r) => r.method === 'POST');
    expect(el.textContent).toContain('Give the schedule a name');

    const name = el.querySelector('#sr-n') as HTMLInputElement;
    name.value = 'Weekly ops';
    name.dispatchEvent(new Event('input'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const post = http.expectOne((r) => r.method === 'POST' && r.url.endsWith('/reports/schedules'));
    expect(post.request.body).toEqual({ name: 'Weekly ops', kind: 'operations', format: 'xlsx', frequency: 'WEEKLY', dayOfWeek: 1, dayOfMonth: null });
  });

  it('hides the controls from people who cannot manage a schedule', () => {
    const { el } = setup([{ ...sched, canManage: false }]);
    expect(el.textContent).not.toContain('Run now');
  });
});

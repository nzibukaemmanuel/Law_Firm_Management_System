import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { fromLocalInput, toLocalInput } from '../../core/legal-models';
import { CalendarPage } from './calendar-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

describe('CalendarPage', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  });

  it('loads a bounded month range and groups events by day', () => {
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(CalendarPage);
    f.detectChanges();
    const req = ctl.expectOne((r) => r.urlWithParams.startsWith('/api/v1/calendar/events?'));
    const q = new URLSearchParams(req.request.urlWithParams.split('?')[1]);
    const from = new Date(q.get('from')!);
    const to = new Date(q.get('to')!);
    expect(to.getTime() - from.getTime()).toBeLessThan(32 * 24 * 3600 * 1000);
    const day = new Date(from.getFullYear(), from.getMonth(), 5, 9, 0).toISOString();
    req.flush(env([{ id: 'e1', eventType: 'HEARING', title: 'Hearing prep', matterReference: 'MT-2026-00001', startsAt: day,
      status: 'SCHEDULED', rescheduleCount: 0, attendees: [], canEdit: true }]));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Hearing prep');
    expect(f.nativeElement.textContent).toContain('MT-2026-00001');
  });

  it('shows an empty state and hides "New event" without CALENDAR_WRITE', () => {
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(CalendarPage);
    f.detectChanges();
    ctl.expectOne((r) => r.urlWithParams.startsWith('/api/v1/calendar/events?')).flush(env([]));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Nothing scheduled this month');
    expect(f.nativeElement.textContent).not.toContain('New event');
  });

  it('round-trips datetime-local values', () => {
    const iso = '2026-12-14T07:30:00.000Z';
    expect(fromLocalInput(toLocalInput(iso))).toBe(iso);
    expect(fromLocalInput('')).toBeNull();
  });
});

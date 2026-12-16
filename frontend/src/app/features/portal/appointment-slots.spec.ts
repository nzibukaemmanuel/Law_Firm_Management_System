import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { AppointmentSlots } from './appointment-slots';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

@Component({ imports: [AppointmentSlots], template: `<lx-appointment-slots />` })
class Host {}

function setup() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(Host);
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement, ctl: TestBed.inject(HttpTestingController) };
}
const settle = async (f: { detectChanges(): void; whenStable(): Promise<unknown> }) => { await f.whenStable(); f.detectChanges(); };

describe('AppointmentSlots', () => {
  it('offers times for a day and lists what is open or booked', async () => {
    const { f, el, ctl } = setup();
    await f.whenStable();
    ctl.expectOne('/api/v1/portal-requests/slots').flush(env([
      { id: 's1', startsAt: '2027-01-05T07:00:00Z', endsAt: '2027-01-05T07:30:00Z', location: 'Office', status: 'OPEN', owner: 'Jane', clientName: null },
      { id: 's2', startsAt: '2027-01-05T07:30:00Z', endsAt: '2027-01-05T08:00:00Z', location: null, status: 'BOOKED', owner: 'Jane', clientName: 'Acme Ltd' }]));
    await settle(f);
    expect(el.textContent).toContain('booked by Acme Ltd');

    const day = el.querySelector<HTMLInputElement>('#sl-d')!;
    day.value = '2027-02-01'; day.dispatchEvent(new Event('input'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const post = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/portal-requests/slots');
    expect(post.request.body).toEqual({ date: '2027-02-01', from: '09:00', to: '12:00', minutes: 30, location: null });
  });

  it('asks for a reason before cancelling a booked time, but not an open one', async () => {
    const { f, el, ctl } = setup();
    await f.whenStable();
    ctl.expectOne('/api/v1/portal-requests/slots').flush(env([
      { id: 's1', startsAt: '2027-01-05T07:00:00Z', endsAt: '2027-01-05T07:30:00Z', location: null, status: 'OPEN', owner: 'Jane', clientName: null },
      { id: 's2', startsAt: '2027-01-05T07:30:00Z', endsAt: '2027-01-05T08:00:00Z', location: null, status: 'BOOKED', owner: 'Jane', clientName: 'Acme Ltd' }]));
    await settle(f);
    const cancels = [...el.querySelectorAll('li button')].filter((b) => b.textContent?.trim() === 'Cancel') as HTMLButtonElement[];
    cancels[1].click();
    f.detectChanges();
    ctl.expectNone((r) => r.method === 'POST');
    expect(el.querySelector('input[aria-label="Reason for cancelling"]')).not.toBeNull();
    cancels[0].click();
    const open = ctl.expectOne('/api/v1/portal-requests/slots/s1/cancel');
    expect(open.request.body).toEqual({ reason: null });
  });
});

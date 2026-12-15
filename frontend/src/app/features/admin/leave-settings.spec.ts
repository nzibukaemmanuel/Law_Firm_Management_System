import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { LeaveSettings } from './leave-settings';

describe('LeaveSettings', () => {
  it('lists leave types and holidays, saves a changed entitlement and adds a holiday', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(LeaveSettings);
    const http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    const type = { code: 'ANNUAL', name: 'Annual leave', annualDays: 18, paid: true, active: true };
    http.expectOne((r) => r.url.endsWith('/leave/types') && r.method === 'GET').flush({ success: true, data: [type] });
    http.expectOne((r) => r.url.includes('/leave/holidays?year=')).flush({ success: true, data: [{ date: '2030-05-01', name: 'Labour Day' }] });
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.textContent).toContain('Annual leave');
    expect(el.textContent).toContain('Labour Day');

    const days = el.querySelector('input[type=number]') as HTMLInputElement;
    days.value = '21';
    days.dispatchEvent(new Event('change'));
    const put = http.expectOne((r) => r.url.endsWith('/leave/types/ANNUAL') && r.method === 'PUT');
    expect(put.request.body).toEqual({ annualDays: 21, active: true });
    put.flush({ success: true, data: type });
    http.expectOne((r) => r.url.endsWith('/leave/types') && r.method === 'GET').flush({ success: true, data: [type] });

    const form = el.querySelector('form') as HTMLFormElement;
    (form.querySelector('#hd') as HTMLInputElement).value = '2030-07-04';
    (form.querySelector('#hd') as HTMLInputElement).dispatchEvent(new Event('input'));
    (form.querySelector('#hn') as HTMLInputElement).value = 'Liberation Day';
    (form.querySelector('#hn') as HTMLInputElement).dispatchEvent(new Event('input'));
    form.dispatchEvent(new Event('submit'));
    const post = http.expectOne((r) => r.url.endsWith('/leave/holidays') && r.method === 'POST');
    expect(post.request.body).toEqual({ date: '2030-07-04', name: 'Liberation Day' });
  });
});

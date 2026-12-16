import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { SmsAdmin } from './sms-admin';

describe('SmsAdmin', () => {
  it('shows today\'s counts and that texts are off', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const f = TestBed.createComponent(SmsAdmin);
    f.detectChanges();
    TestBed.inject(HttpTestingController).expectOne('/api/v1/admin/sms')
      .flush({ success: true, timestamp: 'x', data: { enabled: false, sentToday: 4, failedToday: 1, cappedToday: 2, held: 3, dailyCap: 200, clientDailyCap: 3 } });
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('[data-test=sent]')!.textContent).toBe('4');
    expect(el.querySelector('[data-test=held]')!.textContent).toBe('3');
    expect(el.textContent).toContain('Texts are off');
  });
});

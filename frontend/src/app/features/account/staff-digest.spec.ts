import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { StaffDigest } from './staff-digest';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

describe('StaffDigest', () => {
  it('shows the choice and saves it; texts need a phone number', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const f = TestBed.createComponent(StaffDigest);
    f.detectChanges();
    const ctl = TestBed.inject(HttpTestingController);
    ctl.expectOne('/api/v1/account/digest').flush(env({ email: true, sms: false, hasPhone: false }));
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const boxes = el.querySelectorAll<HTMLInputElement>('input[type=checkbox]');
    expect(boxes[0].checked).toBe(true);
    expect(boxes[1].disabled).toBe(true);
    boxes[0].click();
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Save')) as HTMLButtonElement).click();
    const req = ctl.expectOne((r) => r.method === 'PUT' && r.url === '/api/v1/account/digest');
    expect(req.request.body).toEqual({ email: false, sms: false });
    req.flush(env({ email: false, sms: false, hasPhone: false }));
    f.detectChanges();
    expect(el.textContent).toContain('Saved.');
  });
});

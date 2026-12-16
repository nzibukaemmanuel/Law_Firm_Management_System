import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { PortalSms } from './portal-sms';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const none = { messages: false, documents: false, appointments: false, invoices: false };

@Component({ imports: [PortalSms], template: `<lx-portal-sms />` })
class Host {}

function setup() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(Host);
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement, ctl: TestBed.inject(HttpTestingController) };
}

describe('PortalSms', () => {
  it('shows nothing when the firm has not switched texts on', async () => {
    const { f, el, ctl } = setup();
    ctl.expectOne('/api/v1/portal/sms').flush(env({ available: false, phone: null, confirmed: false, stopped: false, groups: none }));
    await f.whenStable(); f.detectChanges();
    expect(el.textContent?.trim()).toBe('');
  });

  it('asks for a code, then confirms it', async () => {
    const { f, el, ctl } = setup();
    ctl.expectOne('/api/v1/portal/sms').flush(env({ available: true, phone: null, confirmed: false, stopped: false, groups: none }));
    await f.whenStable(); f.detectChanges();
    const phone = el.querySelector<HTMLInputElement>('#sms-p')!;
    phone.value = '078 123 4567';
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Text me a code')) as HTMLButtonElement).click();
    const req = ctl.expectOne('/api/v1/portal/sms/phone');
    expect(req.request.body).toEqual({ phone: '078 123 4567' });
    req.flush(null);
    f.detectChanges();
    const code = el.querySelector<HTMLInputElement>('#sms-c')!;
    code.value = '123456';
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Confirm') as HTMLButtonElement).click();
    const conf = ctl.expectOne('/api/v1/portal/sms/phone/confirm');
    expect(conf.request.body).toEqual({ code: '123456' });
    conf.flush(null);
    ctl.expectOne('/api/v1/portal/sms').flush(env({ available: true, phone: '+25078 *** 67', confirmed: true, stopped: false, groups: none }));
    f.detectChanges();
    expect(el.textContent).toContain('+25078 *** 67');
  });

  it('rejects a code that is not six digits without calling the server', async () => {
    const { f, el, ctl } = setup();
    ctl.expectOne('/api/v1/portal/sms').flush(env({ available: true, phone: null, confirmed: false, stopped: false, groups: none }));
    await f.whenStable(); f.detectChanges();
    el.querySelector<HTMLInputElement>('#sms-p')!.value = '0781234567';
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Text me a code')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/sms/phone').flush(null);
    f.detectChanges();
    el.querySelector<HTMLInputElement>('#sms-c')!.value = '12';
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Confirm') as HTMLButtonElement).click();
    f.detectChanges();
    expect(el.textContent).toContain('Enter the 6-digit code.');
    ctl.expectNone('/api/v1/portal/sms/phone/confirm');
  });
});

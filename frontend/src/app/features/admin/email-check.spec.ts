import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../../core/auth/auth.service';
import { EmailCheck } from './email-check';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

@Component({ imports: [EmailCheck], template: `<lx-email-check />` })
class Host {}

function setup(opts: { problems?: unknown[] } = {}) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
    { provide: AuthService, useValue: { user: signal({ email: 'admin@firm.rw' }), hasAny: () => true } }] });
  const f = TestBed.createComponent(Host);
  f.detectChanges();
  const ctl = TestBed.inject(HttpTestingController);
  ctl.expectOne('/api/v1/admin/email/outbox').flush(env(opts.problems ?? []));
  return { f, el: f.nativeElement as HTMLElement, ctl };
}

describe('EmailCheck', () => {
  it('lists messages that did not go through, without their text, and removes a failed one', async () => {
    const { f, el, ctl } = setup({ problems: [{ id: 'm1', toEmail: 'a@firm.rw', subject: 'Invitation', status: 'FAILED', attempts: 9, lastError: 'connection refused', createdAt: '2026-12-16T08:00:00Z', nextAttemptAt: '2026-12-16T08:00:00Z' }] });
    ctl.expectOne('/api/v1/admin/email').flush(env({ mode: 'SMTP', detail: 'x' }));
    await f.whenStable(); f.detectChanges();
    expect(el.textContent).toContain('Invitation');
    expect(el.textContent).toContain('a@firm.rw');
    expect(el.textContent).toContain('Failed');
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Remove')) as HTMLButtonElement).click();
    const del = ctl.expectOne('/api/v1/admin/email/outbox/m1');
    expect(del.request.method).toBe('DELETE');
    del.flush(null);
    ctl.expectOne('/api/v1/admin/email/outbox').flush(env([]));
  });

  it('shows how email is set up, with no password', async () => {
    const { f, el, ctl } = setup();
    ctl.expectOne('/api/v1/admin/email').flush(env({ mode: 'SMTP', detail: 'Sending through smtp.gmail.com:587 as firm@example.rw' }));
    await f.whenStable(); f.detectChanges();
    expect(el.textContent).toContain('Sending email');
    expect(el.textContent).toContain('smtp.gmail.com:587');
    expect(el.textContent).toContain('never shown here');
  });

  it('sends a test email to the typed address and reports a failure with its reason', async () => {
    const { f, el, ctl } = setup();
    ctl.expectOne('/api/v1/admin/email').flush(env({ mode: 'SMTP', detail: 'x' }));
    f.detectChanges();
    const input = el.querySelector<HTMLInputElement>('#em-to')!;
    expect(input.value).toBe('admin@firm.rw'); // starts with the signed-in admin's address
    input.value = 'owner@firm.rw'; input.dispatchEvent(new Event('input'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = ctl.expectOne('/api/v1/admin/email/test');
    expect(req.request.body).toEqual({ to: 'owner@firm.rw' });
    req.flush(env({ delivered: false, detail: 'AuthenticationFailedException: check the App Password' }));
    f.detectChanges();
    expect(el.textContent).toContain('Not delivered.');
    expect(el.textContent).toContain('App Password');
  });

  it('says when the mail server accepted the message', async () => {
    const { f, el, ctl } = setup();
    ctl.expectOne('/api/v1/admin/email').flush(env({ mode: 'DEV_LOG', detail: 'Development mode' }));
    f.detectChanges();
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    ctl.expectOne('/api/v1/admin/email/test').flush(env({ delivered: true, detail: 'The mail server accepted the message.' }));
    f.detectChanges();
    expect(el.textContent).toContain('Accepted.');
  });
});

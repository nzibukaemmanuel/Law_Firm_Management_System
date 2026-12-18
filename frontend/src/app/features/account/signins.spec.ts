import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { SignIns } from './signins';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const list = [
  { id: 'a', device: 'Chrome on Windows', ip: '10.0.0.1', signedInAt: '2026-12-18T08:00:00Z', lastUsedAt: '2026-12-18T09:00:00Z', current: true },
  { id: 'b', device: 'Chrome on Android', ip: null, signedInAt: '2026-12-17T08:00:00Z', lastUsedAt: '2026-12-17T09:00:00Z', current: false },
  { id: 'c', device: 'Firefox on Linux', ip: null, signedInAt: '2026-12-16T08:00:00Z', lastUsedAt: '2026-12-16T09:00:00Z', current: false },
];

function open() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(SignIns);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/auth/sessions').flush(env(list));
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}

describe('SignIns', () => {
  it('lists the sign-ins, marks this device and offers to end only the others', () => {
    const { el } = open();
    expect(el.textContent).toContain('Chrome on Windows');
    expect(el.textContent).toContain('This device');
    const buttons = Array.from(el.querySelectorAll('button')).map((b) => b.textContent!.trim());
    expect(buttons).toEqual(['Sign out', 'Sign out', 'Sign out the other 2 devices']);
  });

  it('signs out one device and drops it from the list', () => {
    const { f, ctl, el } = open();
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent!.trim() === 'Sign out') as HTMLButtonElement).click();
    const req = ctl.expectOne('/api/v1/auth/sessions/b');
    expect(req.request.method).toBe('DELETE');
    req.flush(null, { status: 204, statusText: 'No Content' });
    f.detectChanges();
    expect(el.querySelector('ul')!.textContent).not.toContain('Chrome on Android');
    expect(el.textContent).toContain('Signed out Chrome on Android.');
    expect(el.textContent).toContain('Firefox on Linux');
    ctl.verify();
  });

  it('signs out all the other devices in one step and keeps this one', () => {
    const { f, ctl, el } = open();
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent!.includes('Sign out the other')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/auth/sessions/end-others').flush(env({ ended: 2 }));
    f.detectChanges();
    expect(el.textContent).toContain('Chrome on Windows');
    expect(el.textContent).not.toContain('Firefox on Linux');
    expect(el.textContent).toContain('Signed out 2 other devices.');
    expect(el.querySelectorAll('button').length).toBe(0);
    ctl.verify();
  });

  it('shows the server message when a sign-in cannot be ended', () => {
    const { f, ctl, el } = open();
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent!.trim() === 'Sign out') as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/auth/sessions/b').flush({ error: { message: 'Not found' } }, { status: 404, statusText: 'Not Found' });
    f.detectChanges();
    expect(el.querySelector('[role=alert]')).not.toBeNull();
    expect(el.textContent).toContain('Chrome on Android');
  });
});

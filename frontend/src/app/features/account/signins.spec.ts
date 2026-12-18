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
});

import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { CalendarFeed } from './calendar-feed';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const off = { active: false, createdAt: null, lastUsedAt: null };
const on = { active: true, createdAt: '2026-12-18T08:00:00Z', lastUsedAt: null };

function open(status: unknown) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(CalendarFeed);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/calendar-feed').flush(env(status));
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}

const btn = (el: HTMLElement, text: string) => Array.from(el.querySelectorAll('button')).find((b) => b.textContent!.trim() === text) as HTMLButtonElement;

describe('CalendarFeed', () => {
  it('offers to make a link when there is none and shows the secret link once it is made', () => {
    const { f, ctl, el } = open(off);
    expect(el.textContent).not.toContain('Turn off');
    btn(el, 'Make my calendar link').click();
    ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/calendar-feed').flush(env({ token: 'SECRET123' }));
    ctl.expectOne((r) => r.method === 'GET' && r.url === '/api/v1/calendar-feed').flush(env(on));
    f.detectChanges();
    const input = el.querySelector('input[aria-label="Calendar link"]') as HTMLInputElement;
    expect(input.value).toBe(`${window.location.origin}/api/v1/calendar-feed/SECRET123/lexora.ics`);
    expect(el.textContent).toContain('shown only now');
    expect(el.textContent).toContain('Not used yet');
  });

  it('replaces the link or turns it off, and then no longer shows the old secret', () => {
    const { f, ctl, el } = open(on);
    btn(el, 'Make a new link').click();
    ctl.expectOne((r) => r.method === 'POST').flush(env({ token: 'NEWSECRET' }));
    ctl.expectOne((r) => r.method === 'GET').flush(env(on));
    f.detectChanges();
    expect(el.querySelector('input[aria-label="Calendar link"]')).not.toBeNull();
    btn(el, 'Turn off').click();
    ctl.expectOne((r) => r.method === 'DELETE' && r.url === '/api/v1/calendar-feed').flush(null, { status: 204, statusText: 'No Content' });
    ctl.expectOne((r) => r.method === 'GET').flush(env(off));
    f.detectChanges();
    expect(el.querySelector('input[aria-label="Calendar link"]')).toBeNull();
    expect(el.textContent).toContain('Make my calendar link');
  });

  it('shows when the link was last used and the server message on a failure', () => {
    const { f, ctl, el } = open({ ...on, lastUsedAt: '2026-12-18T09:30:00Z' });
    expect(el.textContent).toContain('Last used');
    btn(el, 'Turn off').click();
    ctl.expectOne((r) => r.method === 'DELETE').flush({ error: { message: 'Nope' } }, { status: 500, statusText: 'Server Error' });
    f.detectChanges();
    expect(el.querySelector('[role=alert]')).not.toBeNull();
  });
});

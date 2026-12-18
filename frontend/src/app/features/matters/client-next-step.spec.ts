import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ClientUpdatesPanel } from './client-updates-panel';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

@Component({ imports: [ClientUpdatesPanel], template: `<lx-client-updates-panel matterId="m1" [canWrite]="write" />` })
class Host { write = true; }

async function setup(write: boolean, step: { text: string | null; on: string | null }) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(Host);
  f.componentInstance.write = write;
  f.detectChanges();
  const ctl = TestBed.inject(HttpTestingController);
  await f.whenStable();
  ctl.expectOne('/api/v1/matters/m1/client-updates').flush(env([]));
  ctl.expectOne('/api/v1/matters/m1/client-updates/next-step').flush(env(step));
  await f.whenStable();
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}

function type(el: HTMLElement, id: string, value: string) {
  const i = el.querySelector('#' + id) as HTMLInputElement;
  i.value = value; i.dispatchEvent(new Event('input'));
}

describe('Next step for the client (staff panel)', () => {
  it('shows the current next step and saves a change', async () => {
    const { f, ctl, el } = await setup(true, { text: 'Waiting for the court', on: null });
    expect((el.querySelector('#ns-text') as HTMLInputElement).value).toBe('Waiting for the court');
    type(el, 'ns-text', 'We file your reply'); type(el, 'ns-on', '2027-01-20');
    (el.querySelector('[data-testid="next-step-box"] form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const put = ctl.expectOne((r) => r.method === 'PUT' && r.url === '/api/v1/matters/m1/client-updates/next-step');
    expect(put.request.body).toEqual({ text: 'We file your reply', on: '2027-01-20' });
    put.flush(env({ text: 'We file your reply', on: '2027-01-20' }));
    f.detectChanges();
  });

  it('clears the next step when saved empty, and refuses a date without words', async () => {
    const { f, ctl, el } = await setup(true, { text: 'Old step', on: null });
    type(el, 'ns-text', '  ');
    (el.querySelector('[data-testid="next-step-box"] form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const put = ctl.expectOne((r) => r.method === 'PUT');
    expect(put.request.body).toEqual({ text: null, on: null });
    put.flush(env({ text: null, on: null }));
    type(el, 'ns-on', '2027-01-20');
    (el.querySelector('[data-testid="next-step-box"] form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    f.detectChanges();
    ctl.expectNone((r) => r.method === 'PUT');
    expect(el.textContent).toContain('Write the next step, or clear the date');
  });

  it('is read-only for staff who cannot write', async () => {
    const { el } = await setup(false, { text: 'Waiting for the court', on: null });
    expect(el.querySelector('#ns-text')).toBeNull();
    expect(el.querySelector('[data-testid="next-step-box"]')?.textContent).toContain('Waiting for the court');
  });
});

import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ClientUpdatesPanel } from './client-updates-panel';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

@Component({ imports: [ClientUpdatesPanel], template: `<lx-client-updates-panel matterId="m1" [canWrite]="write" />` })
class Host { write = true; }

function setup(write = true) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(Host);
  f.componentInstance.write = write;
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement, ctl: TestBed.inject(HttpTestingController) };
}
const settle = async (f: { detectChanges(): void; whenStable(): Promise<unknown> }) => { await f.whenStable(); f.detectChanges(); };

describe('ClientUpdatesPanel', () => {
  it('lists what the client was told and lets staff share a new update', async () => {
    const { f, el, ctl } = setup();
    await f.whenStable();
    ctl.expectOne('/api/v1/matters/m1/client-updates').flush(env([{ id: 'u1', title: 'Court date set', body: 'In January.', createdAt: '2026-12-01T08:00:00Z', author: 'Jane', retracted: false }]));
    await settle(f);
    expect(el.textContent).toContain('Court date set');
    const title = el.querySelector<HTMLInputElement>('input')!;
    title.value = 'Judgment received'; title.dispatchEvent(new Event('input'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const post = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/matters/m1/client-updates');
    expect(post.request.body).toEqual({ title: 'Judgment received', body: null });
  });

  it('shows read-only for staff who cannot write, and a taken-back update is marked', async () => {
    const { f, el, ctl } = setup(false);
    await f.whenStable();
    ctl.expectOne('/api/v1/matters/m1/client-updates').flush(env([{ id: 'u1', title: 'Wrong', body: null, createdAt: '2026-12-01T08:00:00Z', author: null, retracted: true }]));
    await settle(f);
    expect(el.querySelector('form')).toBeNull();
    expect(el.textContent).toContain('Taken back');
  });
});

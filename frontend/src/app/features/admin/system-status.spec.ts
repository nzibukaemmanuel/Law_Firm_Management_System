import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { SystemStatus } from './system-status';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

@Component({ imports: [SystemStatus], template: `<lx-system-status />` })
class Host {}

function setup() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(Host);
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement, ctl: TestBed.inject(HttpTestingController) };
}

describe('SystemStatus', () => {
  it('says everything is working and lists each check', async () => {
    const { f, el, ctl } = setup();
    ctl.expectOne('/api/v1/admin/status').flush(env({ overall: 'OK', checks: [
      { key: 'database', name: 'Database', state: 'OK', detail: 'Answering in 3 ms.' },
      { key: 'scanner', name: 'Virus scanner', state: 'OFF', detail: 'No scanner is set up.' }] }));
    await f.whenStable(); f.detectChanges();
    expect(el.textContent).toContain('Everything is working');
    expect(el.textContent).toContain('Answering in 3 ms.');
    expect(el.textContent).toContain('Not in use');
  });

  it('shows a problem in plain words and checks again on request', async () => {
    const { f, el, ctl } = setup();
    ctl.expectOne('/api/v1/admin/status').flush(env({ overall: 'DOWN', checks: [
      { key: 'scanner', name: 'Virus scanner', state: 'DOWN', detail: 'The scanner does not answer.' }] }));
    await f.whenStable(); f.detectChanges();
    expect(el.textContent).toContain('Something is not working');
    expect(el.textContent).toContain('Not working');
    (el.querySelector('button') as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/admin/status').flush(env({ overall: 'OK', checks: [] }));
    await f.whenStable(); f.detectChanges();
    expect(el.textContent).toContain('Everything is working');
  });

  it('shows why the page could not load', async () => {
    const { f, el, ctl } = setup();
    ctl.expectOne('/api/v1/admin/status').flush({ success: false, error: { code: 'FORBIDDEN', message: 'You do not have access' } }, { status: 403, statusText: 'Forbidden' });
    await f.whenStable(); f.detectChanges();
    expect(el.querySelector('[role=alert]')).not.toBeNull();
  });
});

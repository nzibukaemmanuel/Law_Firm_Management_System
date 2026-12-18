import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { MatterBudget } from './matter-budget';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const watch = { budget: 100000, invoiced: 60000, unbilled: 25000, used: 85000, percent: 85, level: 'WATCH' };

async function open(canEdit: boolean, status: unknown) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(MatterBudget);
  f.componentRef.setInput('matterId', 'm1');
  f.componentRef.setInput('canEdit', canEdit);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  await f.whenStable();
  ctl.expectOne('/api/v1/matters/m1/budget').flush(env(status));
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}

describe('MatterBudget', () => {
  it('shows what is used against the budget with a warning when nearly used', async () => {
    const { el } = await open(false, watch);
    expect(el.textContent).toContain('RWF 85,000 of RWF 100,000 used (85%)');
    expect(el.textContent).toContain('Nearly used');
    expect(el.textContent).toContain('Invoiced RWF 60,000 + work not yet invoiced RWF 25,000');
    expect(el.querySelector('[role=progressbar]')!.getAttribute('aria-valuenow')).toBe('85');
    expect(Array.from(el.querySelectorAll('button'))).toEqual([]);
  });

  it('says over budget and caps the bar at the full width', async () => {
    const { el } = await open(false, { ...watch, used: 130000, percent: 130, level: 'OVER' });
    expect(el.textContent).toContain('Over budget');
    expect(el.querySelector('[role=progressbar]')!.getAttribute('aria-valuenow')).toBe('100');
  });

  it('invites the lead to set a budget when none exists and saves it', async () => {
    const { f, ctl, el } = await open(true, { budget: null, invoiced: 0, unbilled: 0, used: 0, percent: 0, level: 'NONE' });
    expect(el.textContent).toContain('No budget set');
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent!.includes('Set a budget')) as HTMLButtonElement).click();
    f.detectChanges();
    const input = el.querySelector('#mb-amt') as HTMLInputElement;
    input.value = '1,200,000';
    input.dispatchEvent(new Event('input'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = ctl.expectOne((r) => r.method === 'PUT' && r.url === '/api/v1/matters/m1/budget');
    expect(req.request.body).toEqual({ amount: 1200000 });
    req.flush(env({ budget: 1200000, invoiced: 0, unbilled: 0, used: 0, percent: 0, level: 'OK' }));
    f.detectChanges();
    expect(el.textContent).toContain('of RWF 1,200,000 used (0%)');
  });

  it('refuses an amount that is not a whole number above zero without calling the server', async () => {
    const { f, ctl, el } = await open(true, watch);
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent!.includes('Change')) as HTMLButtonElement).click();
    f.detectChanges();
    const input = el.querySelector('#mb-amt') as HTMLInputElement;
    expect(input.value).toBe('100000');
    input.value = '12.5';
    input.dispatchEvent(new Event('input'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    f.detectChanges();
    expect(el.querySelector('[role=alert]')!.textContent).toContain('whole number');
    ctl.expectNone((r) => r.method === 'PUT');
  });

  it('removes the budget', async () => {
    const { f, ctl, el } = await open(true, watch);
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent!.includes('Change')) as HTMLButtonElement).click();
    f.detectChanges();
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent!.includes('Remove budget')) as HTMLButtonElement).click();
    const req = ctl.expectOne((r) => r.method === 'PUT');
    expect(req.request.body).toEqual({ amount: null });
    req.flush(env({ budget: null, invoiced: 60000, unbilled: 25000, used: 85000, percent: 0, level: 'NONE' }));
    f.detectChanges();
    expect(el.textContent).toContain('No budget set');
  });
});

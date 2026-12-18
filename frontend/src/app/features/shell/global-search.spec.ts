import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { GlobalSearch } from './global-search';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

@Component({ imports: [GlobalSearch], template: `<lx-global-search />` })
class Host {}

const RESULTS = { query: 'acme', groups: [
  { type: 'CLIENT', total: 1, hits: [{ type: 'CLIENT', id: 'c1', title: 'Acme Ltd', subtitle: 'CL-2026-00001' }] },
  { type: 'MATTER', total: 7, hits: [{ type: 'MATTER', id: 'm1', title: 'Acme lease dispute', subtitle: 'MT-2026-00001 - Acme Ltd' }] },
  { type: 'DOCUMENT', total: 1, hits: [{ type: 'DOCUMENT', id: 'd1', title: 'Acme lease', subtitle: 'MT-2026-00001 - lease.pdf' }] },
  { type: 'INVOICE', total: 1, hits: [{ type: 'INVOICE', id: 'i1', title: 'LEX-2026-0001', subtitle: 'Acme Ltd - ISSUED' }] },
] };

function setup(perms = ['CLIENT_READ', 'MATTER_READ', 'DOCUMENT_READ', 'BILLING_READ']) {
  vi.useFakeTimers();
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: (c: string[]) => c.some((x) => perms.includes(x)) } }] });
  const f = TestBed.createComponent(Host);
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement, ctl: TestBed.inject(HttpTestingController), router: TestBed.inject(Router) };
}

function typeInto(el: HTMLElement, value: string) {
  const i = el.querySelector('input') as HTMLInputElement;
  i.value = value; i.dispatchEvent(new Event('input'));
}

afterEach(() => vi.useRealTimers());

describe('GlobalSearch', () => {
  it('waits for a pause in typing, then lists results by area', () => {
    const { f, el, ctl } = setup();
    typeInto(el, 'ac');
    typeInto(el, 'acme');
    vi.advanceTimersByTime(300);
    ctl.expectOne('/api/v1/search?q=acme').flush(env(RESULTS));
    f.detectChanges();
    const text = el.textContent ?? '';
    for (const t of ['Clients', 'Matters', 'Documents', 'Invoices', 'Acme Ltd', 'Acme lease dispute', 'lease.pdf', 'LEX-2026-0001']) expect(text).toContain(t);
    expect(text).toContain('7 in all');
  });

  it('does not search for a single letter', () => {
    const { el, ctl } = setup();
    typeInto(el, 'a');
    vi.advanceTimersByTime(500);
    ctl.expectNone(() => true);
  });

  it('opens the right page for each kind of result', () => {
    const { f, el, ctl, router } = setup();
    const go = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    const open = (n: number) => {
      typeInto(el, 'acme'); vi.advanceTimersByTime(300);
      ctl.expectOne('/api/v1/search?q=acme').flush(env(RESULTS)); f.detectChanges();
      (el.querySelectorAll('[role=option]')[n] as HTMLButtonElement).click(); f.detectChanges();
    };
    open(0); open(1); open(2); open(3);
    expect(go.mock.calls.map((c) => [c[0], c[1]])).toEqual([
      [['/clients', 'c1'], undefined], [['/matters', 'm1'], undefined],
      [['/documents'], { queryParams: { q: 'Acme lease' } }], [['/billing'], { queryParams: { invoice: 'i1' } }],
    ]);
  });

  it('moves with the arrow keys and opens the chosen result with Enter', () => {
    const { f, el, ctl, router } = setup();
    const go = vi.spyOn(router, 'navigate').mockResolvedValue(true);
    typeInto(el, 'acme'); vi.advanceTimersByTime(300);
    ctl.expectOne('/api/v1/search?q=acme').flush(env(RESULTS)); f.detectChanges();
    const input = el.querySelector('input') as HTMLInputElement;
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown' }));
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'ArrowDown' }));
    input.dispatchEvent(new KeyboardEvent('keydown', { key: 'Enter' }));
    expect(go).toHaveBeenCalledWith(['/matters', 'm1']);
  });

  it('closes on Escape and says so when nothing matches', () => {
    const { f, el, ctl } = setup();
    typeInto(el, 'zzzz'); vi.advanceTimersByTime(300);
    ctl.expectOne('/api/v1/search?q=zzzz').flush(env({ query: 'zzzz', groups: [] })); f.detectChanges();
    expect(el.textContent).toContain('Nothing found');
    typeInto(el, 'acme'); vi.advanceTimersByTime(300);
    ctl.expectOne('/api/v1/search?q=acme').flush(env(RESULTS)); f.detectChanges();
    expect(el.querySelector('[role=listbox]')).not.toBeNull();
    (el.querySelector('input') as HTMLInputElement).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape' }));
    f.detectChanges();
    expect(el.querySelector('[role=listbox]')).toBeNull();
  });

  it('ignores a slow answer to an older word', () => {
    const { f, el, ctl } = setup();
    typeInto(el, 'old'); vi.advanceTimersByTime(300);
    const slow = ctl.expectOne('/api/v1/search?q=old');
    typeInto(el, 'acme'); vi.advanceTimersByTime(300);
    ctl.expectOne('/api/v1/search?q=acme').flush(env(RESULTS));
    slow.flush(env({ query: 'old', groups: [{ type: 'CLIENT', total: 1, hits: [{ type: 'CLIENT', id: 'x', title: 'Old news', subtitle: '' }] }] }));
    f.detectChanges();
    expect(el.textContent).toContain('Acme Ltd');
    expect(el.textContent).not.toContain('Old news');
  });

  it('shows no box to someone who can search nothing', () => {
    const { el } = setup(['TASK_READ']);
    expect(el.querySelector('input')).toBeNull();
  });
});

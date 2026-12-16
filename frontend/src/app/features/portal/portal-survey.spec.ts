import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { PortalSurvey } from './portal-survey';

describe('PortalSurvey', () => {
  function setup(list: object[]) {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(PortalSurvey);
    http.expectOne((r) => r.url.endsWith('/portal/feedback/pending')).flush({ data: list });
    f.detectChanges();
    return { f, http, el: f.nativeElement as HTMLElement };
  }
  const btn = (el: HTMLElement, t: string) => Array.from(el.querySelectorAll('button')).find((b) => b.textContent!.trim() === t) as HTMLButtonElement;

  it('shows nothing when there is no closed matter to ask about', () => {
    const { el } = setup([]);
    expect(el.textContent).not.toContain('How did we do');
  });

  it('needs a rating, then sends it and goes away', () => {
    const { f, http, el } = setup([{ matterId: 'm1', reference: 'MT-1', title: 'Lease dispute' }]);
    expect(el.textContent).toContain('Lease dispute');
    btn(el, 'Send').click();
    f.detectChanges();
    expect(el.textContent).toContain('Choose a number');
    btn(el, '4').click();
    (el.querySelector('#sv-c') as HTMLTextAreaElement).value = 'Quick and clear';
    f.detectChanges();
    btn(el, 'Send').click();
    const req = http.expectOne((r) => r.url.endsWith('/portal/matters/m1/feedback'));
    expect(req.request.body).toEqual({ rating: 4, comment: 'Quick and clear' });
    req.flush(null);
    f.detectChanges();
    expect(el.textContent).not.toContain('How did we do');
  });

  it('lets the client skip', () => {
    const { f, http, el } = setup([{ matterId: 'm1', reference: 'MT-1', title: 'Lease dispute' }]);
    btn(el, 'Not now').click();
    http.expectOne((r) => r.url.endsWith('/portal/matters/m1/feedback/skip')).flush(null);
    f.detectChanges();
    expect(el.textContent).not.toContain('How did we do');
  });
});

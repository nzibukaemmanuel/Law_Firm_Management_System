import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { PortalSign } from './portal-sign';

const pending = { id: 's1', documentTitle: 'Lease agreement', versionNo: 1, message: 'Please read', status: 'PENDING', requestedBy: 'Jane Doe', createdAt: '2026-12-01T10:00:00Z', signedName: null, signedAt: null, declineReason: null };

describe('PortalSign', () => {
  function setup() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(PortalSign);
    http.expectOne((r) => r.url.endsWith('/portal/signature-requests')).flush({ data: [pending] });
    f.detectChanges();
    return { f, http, el: f.nativeElement as HTMLElement };
  }
  const button = (el: HTMLElement, text: string) => Array.from(el.querySelectorAll('button')).find((b) => b.textContent!.includes(text)) as HTMLButtonElement;

  it('says it is not a qualified signature and lists what is waiting', () => {
    const { el } = setup();
    expect(el.textContent).toContain('not a qualified electronic signature');
    expect(el.textContent).toContain('Lease agreement');
    expect(el.textContent).toContain('Waiting for you');
  });

  it('will not accept without a typed name and the confirmation', () => {
    const { f, http, el } = setup();
    button(el, 'Accept').click();
    f.detectChanges();
    expect(el.textContent).toContain('Type your full name');
    (el.querySelector('#sg-n-s1') as HTMLInputElement).value = 'Alice Uwase';
    button(el, 'Accept').click();
    f.detectChanges();
    expect(el.textContent).toContain('Tick the box');
    http.expectNone((r) => r.url.endsWith('/sign'));
  });

  it('sends the typed name when confirmed and reloads', () => {
    const { f, http, el } = setup();
    (el.querySelector('#sg-n-s1') as HTMLInputElement).value = 'Alice Uwase';
    (el.querySelector('input[type=checkbox]') as HTMLInputElement).checked = true;
    button(el, 'Accept').click();
    const req = http.expectOne((r) => r.url.endsWith('/portal/signature-requests/s1/sign'));
    expect(req.request.body).toEqual({ typedName: 'Alice Uwase', confirm: true });
    req.flush({ data: {} });
    http.expectOne((r) => r.url.endsWith('/portal/signature-requests')).flush({ data: [{ ...pending, status: 'SIGNED', signedName: 'Alice Uwase', signedAt: '2026-12-02T08:00:00Z' }] });
    f.detectChanges();
    expect(el.textContent).toContain('Accepted as Alice Uwase');
  });
});

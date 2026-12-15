import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { RetentionPage } from './retention-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const doc = { id: 'd1', title: 'Old lease', matterReference: 'M-1', clientName: 'Mukamana Ltd', category: 'Contracts', policy: '7 years', retentionUntil: '2020-01-01',
  daysOverdue: 400, legalHold: false, confidentiality: 'INTERNAL', versions: 2, totalBytes: 10, disposalPending: false };

function setup() {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const fixture = TestBed.createComponent(RetentionPage);
  const http = TestBed.inject(HttpTestingController);
  fixture.detectChanges();
  http.expectOne((r) => r.url.endsWith('/retention/summary')).flush(env({ pastRetention: 1, comingUp: 0, onHold: 0, disposed: 0 }));
  http.expectOne((r) => r.url.includes('/retention/documents?scope=due')).flush(env([doc]));
  fixture.detectChanges();
  return { fixture, http, el: fixture.nativeElement as HTMLElement };
}

const menuItem = (el: HTMLElement, text: string) => Array.from(el.querySelectorAll('[role=menuitem]')).find((b) => b.textContent?.includes(text)) as HTMLElement;

describe('RetentionPage', () => {
  it('lists documents past retention and warns that disposal is permanent and needs approval', () => {
    const { fixture, http, el } = setup();
    expect(el.textContent).toContain('Old lease');
    expect(el.textContent).toContain('400 day(s) past');

    (el.querySelector('button[aria-haspopup=menu]') as HTMLButtonElement).click();
    fixture.detectChanges();
    menuItem(el, 'Request disposal').click();
    fixture.detectChanges();
    expect(el.textContent).toContain('Disposal is permanent');

    // a reason is required before anything is sent
    (el.querySelector('dialog form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    http.expectNone((r) => r.url.endsWith('/dispose'));

    const reason = el.querySelector('#rt-r') as HTMLInputElement;
    reason.value = 'Retention ended, no hold';
    reason.dispatchEvent(new Event('input'));
    (el.querySelector('dialog form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = http.expectOne((r) => r.url.endsWith('/retention/documents/d1/dispose'));
    expect(req.request.body).toEqual({ reason: 'Retention ended, no hold' });
    req.flush(env({ approval: { id: 'a1' } }), { status: 202, statusText: 'Accepted' });
    http.match(() => true).forEach((r) => r.flush(env([])));
    fixture.detectChanges();
    expect(el.textContent).toContain('Sent for approval');
  });

  it('offers to release a legal hold instead of disposal', () => {
    const { fixture, el, http } = setup();
    (el.querySelector('[role=tab]:nth-child(3)') as HTMLElement).click();
    http.expectOne((r) => r.url.endsWith('/retention/summary')).flush(env({ pastRetention: 0, comingUp: 0, onHold: 1, disposed: 0 }));
    http.expectOne((r) => r.url.includes('scope=hold')).flush(env([{ ...doc, legalHold: true, legalHoldReason: 'Litigation notice' }]));
    fixture.detectChanges();
    expect(el.textContent).toContain('Litigation notice');
    (el.querySelector('button[aria-haspopup=menu]') as HTMLButtonElement).click();
    fixture.detectChanges();
    expect(menuItem(el, 'Release legal hold')).toBeTruthy();
    expect(menuItem(el, 'Request disposal')).toBeUndefined();
  });
});

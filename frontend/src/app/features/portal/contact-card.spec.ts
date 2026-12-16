import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { ContactCard } from './contact-card';

describe('ContactCard', () => {
  it('loads the card and saves changes', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(ContactCard);
    http.expectOne((r) => r.method === 'GET' && r.url.endsWith('/portal-requests/contact-card')).flush({ data: { phone: '+250788000000', email: null, address: null, hours: null, urgentNote: null } });
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect((el.querySelector('#cc-p') as HTMLInputElement).value).toBe('+250788000000');
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const put = http.expectOne((r) => r.method === 'PUT' && r.url.endsWith('/portal-requests/contact-card'));
    expect(put.request.body.phone).toBe('+250788000000');
    put.flush({ data: {} });
    f.detectChanges();
    expect(el.textContent).toContain('Saved.');
  });
});

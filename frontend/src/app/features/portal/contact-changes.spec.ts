import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { ContactChanges } from './contact-changes';

const item = {
  id: 'c1', clientId: 'k1', clientName: 'Acme Ltd', current: { phone: '+250788000111', email: null, address: null, city: 'Kigali' },
  proposed: { phone: '+250788999000', email: null, address: null, city: 'Kigali' }, changes: ['phone'], status: 'PENDING', reviewNote: null, createdAt: '2026-12-01T10:00:00Z',
};

describe('ContactChanges', () => {
  function setup() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(ContactChanges);
    http.expectOne((r) => r.url.endsWith('/portal-requests/contact-changes')).flush({ data: [item] });
    f.detectChanges();
    return { f, http };
  }

  it('shows only the fields that changed', () => {
    const { f } = setup();
    const text = (f.nativeElement as HTMLElement).textContent!;
    expect(text).toContain('Acme Ltd');
    expect(text).toContain('+250788999000');
    expect(text).not.toContain('City');
  });

  it('accepts a change and reloads the queue', () => {
    const { f, http } = setup();
    const btn = Array.from((f.nativeElement as HTMLElement).querySelectorAll('button')).find((b) => /Accept/.test(b.textContent!))!;
    btn.click();
    http.expectOne((r) => r.url.endsWith('/contact-changes/c1/accept')).flush({ data: item });
    http.expectOne((r) => r.url.endsWith('/portal-requests/contact-changes')).flush({ data: [] });
    f.detectChanges();
    expect((f.nativeElement as HTMLElement).textContent).toContain('No contact changes are waiting');
  });
});

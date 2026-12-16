import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { PortalHelp } from './portal-help';

describe('PortalHelp', () => {
  function setup(body: object) {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(PortalHelp);
    http.expectOne((r) => r.url.endsWith('/portal/help')).flush({ data: body });
    f.detectChanges();
    return f.nativeElement as HTMLElement;
  }

  it('shows the contact card, the lawyers and the questions', () => {
    const el = setup({ card: { phone: '+250788123456', email: 'hello@firm.rw', address: 'KG 7 Ave', hours: 'Mon-Fri', urgentNote: 'Phone for urgent hearings' }, lawyers: [{ name: 'Jane Doe', email: 'jane@firm.rw', matterReference: 'MT-1' }] });
    expect(el.textContent).toContain('+250788123456');
    expect(el.querySelector('a[href="tel:+250788123456"]')).toBeTruthy();
    expect(el.textContent).toContain('Phone for urgent hearings');
    expect(el.textContent).toContain('Jane Doe');
    expect(el.textContent).toContain('How do I send a document');
  });

  it('points to Messages when the firm has not filled in its card', () => {
    const el = setup({ card: { phone: null, email: null, address: null, hours: null, urgentNote: null }, lawyers: [] });
    expect(el.textContent).toContain('has not added its contact details yet');
  });
});

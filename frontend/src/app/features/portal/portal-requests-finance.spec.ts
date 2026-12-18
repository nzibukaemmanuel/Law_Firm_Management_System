import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../../core/auth/auth.service';
import { PortalRequestsPage } from './portal-requests-page';

function open(perms: string[]) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
    { provide: AuthService, useValue: { hasAny: (c: string[]) => c.some((x) => perms.includes(x)) } }] });
  const ctl = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(PortalRequestsPage);
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}
const tabs = (el: HTMLElement) => Array.from(el.querySelectorAll('[role=tab]')).map((t) => (t.textContent ?? '').trim());

describe('Client requests for finance staff', () => {
  it('lets someone who can confirm payments (but not manage the portal) open the Payments tab, and asks for nothing else', () => {
    const { ctl, el } = open(['PAYMENT_RECORD']);
    expect(tabs(el)).toEqual(['Payments']);
    ctl.expectNone('/api/v1/portal-requests/uploads');
    ctl.expectNone('/api/v1/portal-requests/appointments');
    ctl.expectOne('/api/v1/portal-requests/payment-claims').flush({ success: true, timestamp: 'x', data: [] });
  });

  it('shows everything to someone who can do both, and hides Payments from someone who cannot confirm them', () => {
    const both = open(['PORTAL_MANAGE', 'PAYMENT_RECORD']);
    expect(tabs(both.el)).toContain('Payments');
    expect(tabs(both.el)).toContain('Contact card');
    TestBed.resetTestingModule();
    const lawyer = open(['PORTAL_MANAGE']);
    expect(tabs(lawyer.el)).not.toContain('Payments');
  });
});

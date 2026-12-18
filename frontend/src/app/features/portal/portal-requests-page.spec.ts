import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../../core/auth/auth.service';
import { PortalRequestsPage } from './portal-requests-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const upload = { id: 'u1', clientId: 'c1', clientName: 'Acme Ltd', matterReference: 'MT-1', filename: 'lease.pdf', sizeBytes: 2048, status: 'PENDING', createdAt: '2026-12-14T08:00:00Z' };
const appt = { id: 'a1', clientId: 'c1', clientName: 'Acme Ltd', preferredStart: '2027-01-15T08:30:00Z', durationMinutes: 45, topic: 'Review the draft', status: 'PENDING', createdAt: '2026-12-14T08:00:00Z' };

describe('PortalRequestsPage', () => {
  beforeEach(() => { HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); }; });

  function setup() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
      { provide: AuthService, useValue: { hasAny: (c: string[]) => c.includes('PORTAL_MANAGE') } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(PortalRequestsPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/portal-requests/uploads').flush(env([upload]));
    ctl.expectOne('/api/v1/portal-requests/appointments').flush(env([appt]));
    f.detectChanges();
    return { f, ctl, el: f.nativeElement as HTMLElement };
  }

  it('lists what is waiting, with counts', () => {
    const { el } = setup();
    expect(el.textContent).toContain('lease.pdf');
    expect(el.textContent).toContain('Acme Ltd');
    expect(el.textContent).toContain('Documents (1)');
    expect(el.textContent).toContain('Appointments (1)');
  });

  it('accepts a document with the title and sharing choice', () => {
    const { f, ctl, el } = setup();
    ([...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Accept') as HTMLButtonElement).click();
    f.detectChanges();
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const post = ctl.expectOne('/api/v1/portal-requests/uploads/u1/accept');
    expect(post.request.body).toEqual({ title: 'lease.pdf', sharedWithClient: true });
    post.flush(env({}));
    ctl.expectOne('/api/v1/portal-requests/uploads').flush(env([]));
    ctl.expectOne('/api/v1/portal-requests/appointments').flush(env([appt]));
  });

  it('will not reject without a reason', () => {
    const { f, ctl, el } = setup();
    ([...el.querySelectorAll('button')].find((b) => b.textContent?.trim() === 'Reject') as HTMLButtonElement).click();
    f.detectChanges();
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    f.detectChanges();
    ctl.expectNone((r) => r.method === 'POST');
    expect(el.textContent).toContain('Give a reason.');
  });
});

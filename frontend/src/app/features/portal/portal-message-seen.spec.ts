import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { PortalPage } from './portal-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const HOME = { nextAppointment: null, unreadMessages: 0, unpaidInvoices: 0, overdueInvoices: 0, balanceDue: 0, newDocuments: 0, pendingUploads: 0, pendingAppointments: 0, activeMatters: 0 };

describe('Portal messages: seen by the firm', () => {
  it('shows when the firm has seen what the client wrote, and nothing under the firm\'s messages', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(PortalPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/portal/me').flush(env({ clientName: 'Acme Ltd', clientReference: 'CL-1', fullName: 'Aline' }));
    ctl.expectOne('/api/v1/portal/home').flush(env(HOME));
    ctl.expectOne('/api/v1/portal/feedback/pending').flush(env([]));
    ctl.expectOne('/api/v1/notifications').flush(env({ unread: 0, items: [] }));
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    ([...el.querySelectorAll('[role=tab]')].find((b) => b.textContent?.includes('Messages')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/messages').flush(env([
      { id: 'a', senderKind: 'STAFF', senderName: 'Jane', body: 'Please send the lease', createdAt: '2026-12-14T08:00:00Z', read: true, readAt: '2026-12-14T09:00:00Z' },
      { id: 'b', senderKind: 'CLIENT', senderName: 'You', body: 'Sent', createdAt: '2026-12-14T10:00:00Z', read: true, readAt: '2026-12-14T11:00:00Z' },
      { id: 'c', senderKind: 'CLIENT', senderName: 'You', body: 'Another', createdAt: '2026-12-14T12:00:00Z', read: false, readAt: null },
    ]));
    f.detectChanges();
    const marks = el.querySelectorAll('[data-testid="seen"]');
    expect(marks.length).toBe(1);
    expect(marks[0].textContent).toContain('Seen by your law firm');
  });
});

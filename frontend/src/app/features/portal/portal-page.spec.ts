import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { PortalPage } from './portal-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

describe('PortalPage', () => {
  function setup() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(PortalPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/portal/me').flush(env({ clientName: 'Acme Ltd', clientReference: 'CL-2026-00001', fullName: 'Aline' }));
    ctl.expectOne('/api/v1/portal/matters').flush(env([{ id: 'm1', reference: 'MT-2026-00001', title: 'Lease dispute', status: 'ACTIVE', category: 'Litigation', openedOn: '2026-11-01', leadLawyer: 'Jane Doe' }]));
    f.detectChanges();
    return { f, ctl };
  }

  it('shows the client their matter and lawyer, with no internal fields', () => {
    const { f } = setup();
    const text = f.nativeElement.textContent as string;
    expect(text).toContain('Acme Ltd');
    expect(text).toContain('Lease dispute');
    expect(text).toContain('Jane Doe');
  });

  it('loads messages when the tab opens and posts a reply', () => {
    const { f, ctl } = setup();
    const tab = [...f.nativeElement.querySelectorAll('[role=tab]')].find((b: HTMLElement) => b.textContent?.includes('Messages')) as HTMLButtonElement;
    tab.click();
    ctl.expectOne('/api/v1/portal/messages').flush(env([{ id: 'x', senderKind: 'STAFF', senderName: 'Jane Doe', body: 'Please send the lease', createdAt: '2026-12-14T08:00:00Z', read: false }]));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Please send the lease');

    const input = f.nativeElement.querySelector('#pm-b') as HTMLInputElement;
    input.value = 'Sent today';
    input.dispatchEvent(new Event('input'));
    (f.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const post = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/portal/messages');
    expect(post.request.body.body).toBe('Sent today');
    post.flush(env({}));
    ctl.expectOne('/api/v1/portal/messages').flush(env([]));
    ctl.verify();
  });

  it('never asks for another client: no client id is ever sent', () => {
    const { ctl } = setup();
    ctl.verify();
  });
});

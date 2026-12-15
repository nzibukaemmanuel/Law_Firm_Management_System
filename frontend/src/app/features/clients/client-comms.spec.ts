import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../../core/auth/auth.service';
import { ClientComms } from './client-comms';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

@Component({ imports: [ClientComms], template: `<lx-client-comms clientId="c1" />` })
class Host {}

describe('ClientComms', () => {
  it('hides portal management without PORTAL_MANAGE and still shows messages', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
      { provide: AuthService, useValue: { hasAny: (c: string[]) => c.includes('COMMUNICATION_SEND') } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    await f.whenStable();
    ctl.expectNone('/api/v1/clients/c1/portal-users');
    ctl.expectOne('/api/v1/clients/c1/messages').flush(env([{ id: 'm', senderKind: 'CLIENT', senderName: 'Client', body: 'Hello firm', createdAt: '2026-12-14T08:00:00Z', read: false }]));
    ctl.expectOne('/api/v1/clients/c1/communications').flush(env([]));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Hello firm');
    expect(f.nativeElement.textContent).not.toContain('Client portal access');
    ctl.verify();
  });

  it('invites a portal user with the typed name and email', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
      { provide: AuthService, useValue: { hasAny: () => true } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    await f.whenStable();
    ctl.expectOne('/api/v1/clients/c1/portal-users').flush(env([]));
    ctl.expectOne('/api/v1/clients/c1/messages').flush(env([]));
    ctl.expectOne('/api/v1/clients/c1/communications').flush(env([]));
    f.detectChanges();
    for (const [id, v] of [['pu-n', 'Aline'], ['pu-e', 'aline@acme.rw']]) {
      const i = f.nativeElement.querySelector('#' + id) as HTMLInputElement;
      i.value = v;
      i.dispatchEvent(new Event('input'));
    }
    (f.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/clients/c1/portal-users');
    expect(req.request.body).toEqual({ fullName: 'Aline', email: 'aline@acme.rw' });
    req.flush(env({}));
    ctl.match(() => true);
  });

  it('offers Resend invitation only to portal users who have not activated, and sends it', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
      { provide: AuthService, useValue: { hasAny: () => true } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    await f.whenStable();
    ctl.expectOne('/api/v1/clients/c1/portal-users').flush(env([
      { userId: 'u-pending', email: 'new@acme.rw', fullName: 'New Person', status: 'PENDING' },
      { userId: 'u-active', email: 'old@acme.rw', fullName: 'Old Person', status: 'ACTIVE' }]));
    ctl.expectOne('/api/v1/clients/c1/messages').flush(env([]));
    ctl.expectOne('/api/v1/clients/c1/communications').flush(env([]));
    f.detectChanges();

    const open = (name: string) => (f.nativeElement.querySelector('button[aria-label="Actions for ' + name + '"]') as HTMLElement).click();
    const items = () => Array.from(f.nativeElement.querySelectorAll('[role=menuitem]')).map((i) => (i as HTMLElement).textContent!.trim());
    open('Old Person');
    f.detectChanges();
    expect(items()).toEqual(['Revoke access']);
    open('Old Person'); // close it again
    f.detectChanges();
    open('New Person');
    f.detectChanges();
    expect(items()).toEqual(['Resend invitation', 'Revoke access']);

    (Array.from(f.nativeElement.querySelectorAll('[role=menuitem]')).find((i) => (i as HTMLElement).textContent!.includes('Resend')) as HTMLElement).click();
    ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/clients/c1/portal-users/u-pending/invite').flush(null);
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Invitation sent again to new@acme.rw');
    ctl.match(() => true);
  });
});

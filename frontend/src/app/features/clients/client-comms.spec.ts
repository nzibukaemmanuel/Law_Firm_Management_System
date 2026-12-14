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
});

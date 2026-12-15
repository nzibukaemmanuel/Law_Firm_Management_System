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
  beforeEach(() => { HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); }; });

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
    expect(f.nativeElement.textContent).not.toContain('Hello firm'); // the thread lives in the chat pop-up
    expect(f.nativeElement.textContent).toContain('1 message');
    expect(f.nativeElement.textContent).not.toContain('Client portal access');
    [...f.nativeElement.querySelectorAll('button')].find((x: HTMLButtonElement) => x.textContent!.includes('Open chat'))!.click();
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Hello firm');
    ctl.verify();
  });

  it('deletes a message with a reason when the user may', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
      { provide: AuthService, useValue: { hasAny: (c: string[]) => c.includes('MESSAGE_DELETE') } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    await f.whenStable();
    ctl.expectOne('/api/v1/clients/c1/messages').flush(env([{ id: 'm1', senderKind: 'STAFF', senderName: 'Admin', body: 'Here is the link', createdAt: '2026-12-14T08:00:00Z', read: true }]));
    ctl.expectOne('/api/v1/clients/c1/communications').flush(env([]));
    const el: HTMLElement = f.nativeElement;
    const btn = (t: string) => [...el.querySelectorAll('button')].find((x) => x.textContent!.trim() === t)!;
    btn('Open chat').click();
    f.detectChanges();
    btn('Delete').click();
    f.detectChanges();
    expect(btn('Delete message').disabled).toBe(true); // a reason is required
    const input = el.querySelector<HTMLInputElement>('#md-reason')!;
    input.value = 'Sent in error';
    input.dispatchEvent(new Event('input'));
    f.detectChanges();
    btn('Delete message').click();
    const req = ctl.expectOne('/api/v1/clients/c1/messages/m1/delete');
    expect(req.request.body).toEqual({ reason: 'Sent in error' });
    req.flush(env(null));
    ctl.expectOne('/api/v1/clients/c1/messages').flush(env([]));
    ctl.expectOne('/api/v1/clients/c1/communications').flush(env([]));
    f.detectChanges();
    expect(el.textContent).toContain('No messages.');
  });

  it('offers no delete without the permission', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
      { provide: AuthService, useValue: { hasAny: (c: string[]) => c.includes('COMMUNICATION_SEND') } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    await f.whenStable();
    ctl.expectOne('/api/v1/clients/c1/messages').flush(env([{ id: 'm1', senderKind: 'STAFF', senderName: 'Admin', body: 'Hi', createdAt: '2026-12-14T08:00:00Z', read: true }]));
    ctl.expectOne('/api/v1/clients/c1/communications').flush(env([]));
    [...f.nativeElement.querySelectorAll('button')].find((x: HTMLButtonElement) => x.textContent!.includes('Open chat'))!.click();
    f.detectChanges();
    expect([...f.nativeElement.querySelectorAll('button')].some((x: HTMLButtonElement) => x.textContent!.trim() === 'Delete')).toBe(false);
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
    expect(items()).toEqual(['Resend invitation', 'Remove portal login', 'Erase login']);

    (Array.from(f.nativeElement.querySelectorAll('[role=menuitem]')).find((i) => (i as HTMLElement).textContent!.includes('Resend')) as HTMLElement).click();
    ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/clients/c1/portal-users/u-pending/invite').flush(null);
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Invitation sent again to new@acme.rw');
    ctl.match(() => true);
  });

  it('removes a never-used portal login after confirmation, and keeps it if cancelled', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
      { provide: AuthService, useValue: { hasAny: () => true } }] });
    HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    await f.whenStable();
    ctl.expectOne('/api/v1/clients/c1/portal-users').flush(env([{ userId: 'u-pending', email: 'new@acme.rw', fullName: 'New Person', status: 'PENDING' }]));
    ctl.expectOne('/api/v1/clients/c1/messages').flush(env([]));
    ctl.expectOne('/api/v1/clients/c1/communications').flush(env([]));
    f.detectChanges();

    const pick = (label: string) => {
      (f.nativeElement.querySelector('button[aria-label="Actions for New Person"]') as HTMLElement).click();
      f.detectChanges();
      (Array.from(f.nativeElement.querySelectorAll('[role=menuitem]')).find((i) => (i as HTMLElement).textContent!.includes(label)) as HTMLElement).click();
      f.detectChanges();
    };
    const button = (text: string) => Array.from(f.nativeElement.querySelectorAll('lx-modal button')).find((b) => (b as HTMLElement).textContent!.trim() === text) as HTMLElement;

    pick('Remove portal login');
    expect(f.nativeElement.textContent).toContain('new@acme.rw');
    button('Cancel').click();
    f.detectChanges();
    ctl.expectNone((r) => r.method === 'DELETE');

    pick('Remove portal login');
    button('Remove').click();
    ctl.expectOne((r) => r.method === 'DELETE' && r.url === '/api/v1/clients/c1/portal-users/u-pending?permanent=true').flush(null);
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Removed the portal login for new@acme.rw');
    ctl.match(() => true);
  });

  it('erases a revoked login with a reason, and only offers it with PORTAL_ERASE', async () => {
    const run = async (perms: string[]) => {
      TestBed.resetTestingModule();
      TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
        { provide: AuthService, useValue: { hasAny: (c: string[]) => c.some((x) => perms.includes(x)) } }] });
      const ctl = TestBed.inject(HttpTestingController);
      const f = TestBed.createComponent(Host);
      f.detectChanges();
      await f.whenStable();
      ctl.expectOne('/api/v1/clients/c1/portal-users').flush(env([{ userId: 'u-off', email: 'old@acme.rw', fullName: 'Old Person', status: 'DISABLED' }]));
      ctl.expectOne('/api/v1/clients/c1/messages').flush(env([]));
      ctl.expectOne('/api/v1/clients/c1/communications').flush(env([]));
      f.detectChanges();
      return { ctl, f };
    };
    const without = await run(['PORTAL_MANAGE']);
    expect(without.f.nativeElement.querySelector('button[aria-label="Actions for Old Person"]')).toBeNull();

    const { ctl, f } = await run(['PORTAL_MANAGE', 'PORTAL_ERASE']);
    (f.nativeElement.querySelector('button[aria-label="Actions for Old Person"]') as HTMLElement).click();
    f.detectChanges();
    (Array.from(f.nativeElement.querySelectorAll('[role=menuitem]')).find((i) => (i as HTMLElement).textContent!.includes('Erase login')) as HTMLElement).click();
    f.detectChanges();
    const btn = () => Array.from(f.nativeElement.querySelectorAll('lx-modal button')).find((b) => (b as HTMLElement).textContent!.trim() === 'Erase login') as HTMLButtonElement;
    expect(btn().disabled).toBe(true);
    const input = f.nativeElement.querySelector('#er-reason') as HTMLInputElement;
    input.value = 'Left the company';
    input.dispatchEvent(new Event('input'));
    f.detectChanges();
    btn().click();
    const req = ctl.expectOne('/api/v1/clients/c1/portal-users/u-off/erase');
    expect(req.request.body).toEqual({ reason: 'Left the company' });
    req.flush(env({ erased: false, approval: { id: 'a1' } }), { status: 202, statusText: 'Accepted' });
    ctl.match(() => true);
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('sent for approval');
  });
});

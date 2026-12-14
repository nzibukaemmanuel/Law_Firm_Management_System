import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from './auth.service';
import { API_BASE } from './config';
import { MemoryTokenStore, TokenStore } from './token-store';

const user = { id: 'u1', email: 'a@firm.rw', fullName: 'Aline', roles: ['LAWYER'], permissions: ['TASK_READ'], mfaEnabled: false };
const reply = (refresh?: string) => ({ success: true, data: { accessToken: 'access-1', expiresIn: 600, user, ...(refresh ? { refreshToken: refresh } : {}) } });

describe('AuthService (mobile)', () => {
  let auth: AuthService;
  let ctl: HttpTestingController;
  let store: MemoryTokenStore;

  beforeEach(() => {
    store = new MemoryTokenStore();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), { provide: TokenStore, useValue: store }] });
    auth = TestBed.inject(AuthService);
    ctl = TestBed.inject(HttpTestingController);
  });

  it('signs in as the mobile client and keeps the refresh token only in the secure store', async () => {
    const done = new Promise<void>((res) => auth.login('a@firm.rw', 'pw').subscribe(() => res()));
    const req = ctl.expectOne(`${API_BASE}/auth/login`);
    expect(req.request.headers.get('X-Lexora-Client')).toBe('mobile');
    expect(req.request.body).toEqual({ email: 'a@firm.rw', password: 'pw' });
    req.flush(reply('refresh-1'));
    await done;
    expect(await store.get()).toBe('refresh-1');
    expect(auth.accessToken()).toBe('access-1');
    expect(auth.isAuthenticated()).toBe(true);
    expect(JSON.stringify(localStorage)).not.toContain('refresh-1');
  });

  it('sends the MFA code when given one', () => {
    auth.login('a@firm.rw', 'pw', '123456').subscribe();
    expect(ctl.expectOne(`${API_BASE}/auth/login`).request.body.mfaCode).toBe('123456');
  });

  it('restores a saved session by rotating the refresh token', async () => {
    await store.set('refresh-1');
    const done = new Promise<boolean>((res) => auth.restore().subscribe(res));
    await Promise.resolve();
    await new Promise((r) => setTimeout(r));
    const req = ctl.expectOne(`${API_BASE}/auth/refresh`);
    expect(req.request.body).toEqual({ refreshToken: 'refresh-1' });
    req.flush(reply('refresh-2'));
    expect(await done).toBe(true);
    expect(await store.get()).toBe('refresh-2');
  });

  it('starts signed out when nothing is saved', async () => {
    expect(await new Promise<boolean>((res) => auth.restore().subscribe(res))).toBe(false);
    ctl.expectNone(`${API_BASE}/auth/refresh`);
  });

  it('lets parallel refreshes share one request, because refresh tokens work once', async () => {
    await store.set('refresh-1');
    auth.refresh().subscribe();
    auth.refresh().subscribe();
    await new Promise((r) => setTimeout(r));
    const reqs = ctl.match(`${API_BASE}/auth/refresh`);
    expect(reqs.length).toBe(1);
    reqs[0].flush(reply('refresh-2'));
  });

  it('signing out tells the server, then forgets everything on the device', async () => {
    await store.set('refresh-1');
    const done = new Promise<void>((res) => auth.signOut().subscribe(() => res()));
    await new Promise((r) => setTimeout(r));
    const req = ctl.expectOne(`${API_BASE}/auth/logout`);
    expect(req.request.body).toEqual({ refreshToken: 'refresh-1' });
    req.flush(null, { status: 204, statusText: 'No Content' });
    await done;
    expect(await store.get()).toBeNull();
    expect(auth.accessToken()).toBeNull();
    expect(auth.isAuthenticated()).toBe(false);
  });

  it('still forgets the session when the server cannot be reached to sign out', async () => {
    await store.set('refresh-1');
    const done = new Promise<void>((res) => auth.signOut().subscribe(() => res()));
    await new Promise((r) => setTimeout(r));
    ctl.expectOne(`${API_BASE}/auth/logout`).error(new ProgressEvent('error'));
    await done;
    expect(await store.get()).toBeNull();
  });

  it('checks permissions for what to show', () => {
    auth.login('a@firm.rw', 'pw').subscribe();
    ctl.expectOne(`${API_BASE}/auth/login`).flush(reply());
    expect(auth.hasAny(['TASK_READ'])).toBe(true);
    expect(auth.hasAny(['BILLING_WRITE'])).toBe(false);
    expect(auth.hasAny([])).toBe(true);
  });
});

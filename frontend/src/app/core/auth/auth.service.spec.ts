import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from './auth.service';

const user = { id: 'u1', email: 'a@b.rw', fullName: 'Ann Lawyer', roles: ['LAWYER'], permissions: ['MATTER_READ', 'CLIENT_READ'], mfaEnabled: false };
const envelope = (data: unknown) => ({ success: true, timestamp: 'now', data });

describe('AuthService', () => {
  let auth: AuthService;
  let http: HttpTestingController;

  beforeEach(() => {
    localStorage.clear(); // other specs (language choice) may have left a setting behind
    sessionStorage.clear();
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    auth = TestBed.inject(AuthService);
    http = TestBed.inject(HttpTestingController);
  });
  afterEach(() => http.verify());

  it('login stores the user and keeps the token in memory only', () => {
    auth.login('a@b.rw', 'pw').subscribe();
    const req = http.expectOne('/api/v1/auth/login');
    expect(req.request.body).toEqual({ email: 'a@b.rw', password: 'pw', mfaCode: undefined });
    req.flush(envelope({ accessToken: 'tok', expiresIn: 600, user }));

    expect(auth.isAuthenticated()).toBe(true);
    expect(auth.accessToken()).toBe('tok');
    expect(localStorage.length).toBe(0);
    expect(sessionStorage.length).toBe(0);
  });

  it('hasAny checks permissions and treats an empty requirement as allowed', () => {
    auth.login('a@b.rw', 'pw').subscribe();
    http.expectOne('/api/v1/auth/login').flush(envelope({ accessToken: 't', expiresIn: 600, user }));
    expect(auth.hasAny(['MATTER_READ'])).toBe(true);
    expect(auth.hasAny(['USER_MANAGE', 'CLIENT_READ'])).toBe(true);
    expect(auth.hasAny(['USER_MANAGE'])).toBe(false);
    expect(auth.hasAny([])).toBe(true);
  });

  it('concurrent refresh calls share one request (single flight)', () => {
    auth.refresh().subscribe();
    auth.refresh().subscribe();
    http.expectOne('/api/v1/auth/refresh').flush(envelope({ accessToken: 'new', expiresIn: 600, user }));
    expect(auth.accessToken()).toBe('new');
  });

  it('restore() leaves the user signed out when there is no valid session', () => {
    let result: boolean | undefined;
    auth.restore().subscribe((r) => (result = r));
    http.expectOne('/api/v1/auth/refresh').flush({ success: false }, { status: 401, statusText: 'Unauthorized' });
    expect(result).toBe(false);
    expect(auth.isAuthenticated()).toBe(false);
  });

  it('logout clears the session even if the server call fails', () => {
    auth.login('a@b.rw', 'pw').subscribe();
    http.expectOne('/api/v1/auth/login').flush(envelope({ accessToken: 't', expiresIn: 600, user }));
    auth.logout().subscribe();
    http.expectOne('/api/v1/auth/logout').flush(null, { status: 500, statusText: 'err' });
    expect(auth.isAuthenticated()).toBe(false);
    expect(auth.accessToken()).toBeNull();
  });
});

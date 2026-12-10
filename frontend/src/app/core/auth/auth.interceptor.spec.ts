import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';

const user = { id: 'u1', email: 'a@b.rw', fullName: 'Ann', roles: ['LAWYER'], permissions: [], mfaEnabled: false };
const envelope = (data: unknown) => ({ success: true, timestamp: 'now', data });

describe('authInterceptor', () => {
  let http: HttpClient;
  let ctl: HttpTestingController;
  let auth: AuthService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting(), provideRouter([{ path: 'login', children: [] }])],
    });
    http = TestBed.inject(HttpClient);
    ctl = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    auth.login('a@b.rw', 'pw').subscribe();
    ctl.expectOne('/api/v1/auth/login').flush(envelope({ accessToken: 'old', expiresIn: 600, user }));
  });
  afterEach(() => ctl.verify());

  it('adds the bearer token to API calls but not to public auth endpoints', () => {
    http.get('/api/v1/users').subscribe();
    expect(ctl.expectOne('/api/v1/users').request.headers.get('Authorization')).toBe('Bearer old');

    http.post('/api/v1/auth/forgot-password', {}).subscribe();
    expect(ctl.expectOne('/api/v1/auth/forgot-password').request.headers.has('Authorization')).toBe(false);
  });

  it('refreshes once on a 401 and retries the request with the new token', () => {
    let body: unknown;
    http.get('/api/v1/users').subscribe((b) => (body = b));
    ctl.expectOne('/api/v1/users').flush({}, { status: 401, statusText: 'Unauthorized' });
    ctl.expectOne('/api/v1/auth/refresh').flush(envelope({ accessToken: 'fresh', expiresIn: 600, user }));
    const retry = ctl.expectOne('/api/v1/users');
    expect(retry.request.headers.get('Authorization')).toBe('Bearer fresh');
    retry.flush({ ok: true });
    expect(body).toEqual({ ok: true });
  });

  it('signs the user out when the refresh fails', () => {
    let failed = false;
    http.get('/api/v1/users').subscribe({ error: () => (failed = true) });
    ctl.expectOne('/api/v1/users').flush({}, { status: 401, statusText: 'Unauthorized' });
    ctl.expectOne('/api/v1/auth/refresh').flush({}, { status: 401, statusText: 'Unauthorized' });
    expect(failed).toBe(true);
    expect(auth.isAuthenticated()).toBe(false);
  });

  it('does not try to refresh on non-401 errors', () => {
    let status = 0;
    http.get('/api/v1/users').subscribe({ error: (e) => (status = e.status) });
    ctl.expectOne('/api/v1/users').flush({}, { status: 403, statusText: 'Forbidden' });
    expect(status).toBe(403);
  });
});

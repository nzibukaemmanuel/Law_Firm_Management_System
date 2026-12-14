import { HttpClient, provideHttpClient, withInterceptors } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { authInterceptor } from './auth.interceptor';
import { AuthService } from './auth.service';
import { API_BASE } from './config';
import { MemoryTokenStore, TokenStore } from './token-store';

const login = { success: true, data: { accessToken: 'a1', expiresIn: 600, refreshToken: 'r1', user: { id: 'u', email: 'e', fullName: 'F', roles: [], permissions: [], mfaEnabled: false } } };

describe('authInterceptor (mobile)', () => {
  let http: HttpClient;
  let ctl: HttpTestingController;
  let auth: AuthService;

  beforeEach(() => {
    TestBed.configureTestingModule({
      providers: [provideRouter([{ path: 'login', children: [] }]), provideHttpClient(withInterceptors([authInterceptor])), provideHttpClientTesting(), { provide: TokenStore, useValue: new MemoryTokenStore() }],
    });
    http = TestBed.inject(HttpClient);
    ctl = TestBed.inject(HttpTestingController);
    auth = TestBed.inject(AuthService);
    auth.login('e', 'p').subscribe();
    ctl.expectOne(`${API_BASE}/auth/login`).flush(login);
  });

  it('adds the access token to calls to the firm server only', () => {
    http.get(`${API_BASE}/tasks`).subscribe();
    expect(ctl.expectOne(`${API_BASE}/tasks`).request.headers.get('Authorization')).toBe('Bearer a1');
    http.get('https://elsewhere.example/x').subscribe();
    expect(ctl.expectOne('https://elsewhere.example/x').request.headers.has('Authorization')).toBe(false);
  });

  it('refreshes once on a 401 and retries with the new token', async () => {
    let result: unknown;
    http.get(`${API_BASE}/tasks`).subscribe((r) => (result = r));
    ctl.expectOne(`${API_BASE}/tasks`).flush({}, { status: 401, statusText: 'Unauthorized' });
    await new Promise((r) => setTimeout(r));
    ctl.expectOne(`${API_BASE}/auth/refresh`).flush({ success: true, data: { ...login.data, accessToken: 'a2', refreshToken: 'r2' } });
    await new Promise((r) => setTimeout(r));
    const retry = ctl.expectOne(`${API_BASE}/tasks`);
    expect(retry.request.headers.get('Authorization')).toBe('Bearer a2');
    retry.flush({ ok: true });
    expect(result).toEqual({ ok: true });
  });

  it('signs the person out on this device when the refresh fails', async () => {
    let failed = false;
    http.get(`${API_BASE}/tasks`).subscribe({ error: () => (failed = true) });
    ctl.expectOne(`${API_BASE}/tasks`).flush({}, { status: 401, statusText: 'Unauthorized' });
    await new Promise((r) => setTimeout(r));
    ctl.expectOne(`${API_BASE}/auth/refresh`).flush({}, { status: 401, statusText: 'Unauthorized' });
    await new Promise((r) => setTimeout(r));
    expect(failed).toBe(true);
    expect(auth.isAuthenticated()).toBe(false);
  });

  it('does not retry other errors', () => {
    let status = 0;
    http.get(`${API_BASE}/tasks`).subscribe({ error: (e) => (status = e.status) });
    ctl.expectOne(`${API_BASE}/tasks`).flush({}, { status: 403, statusText: 'Forbidden' });
    expect(status).toBe(403);
    ctl.expectNone(`${API_BASE}/auth/refresh`);
  });
});

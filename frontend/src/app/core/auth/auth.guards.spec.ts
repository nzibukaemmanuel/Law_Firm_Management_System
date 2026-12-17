import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ActivatedRouteSnapshot, Router, RouterStateSnapshot, UrlTree, provideRouter } from '@angular/router';
import { authGuard, guestGuard, permissionGuard } from './auth.guards';
import { AuthService } from './auth.service';

describe('route guards', () => {
  const authenticated = signal(false);
  let allowed: string[] = [];

  let currentUser: { mfaSetupRequired?: boolean } | null = null;

  beforeEach(() => {
    currentUser = null;
    authenticated.set(false);
    allowed = [];
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: { isAuthenticated: authenticated, user: () => currentUser, hasAny: (c?: string[]) => !c?.length || c.some((x) => allowed.includes(x)) } },
      ],
    });
  });

  const run = (guard: typeof authGuard, data: Record<string, unknown> = {}, url = '/admin/users') =>
    TestBed.runInInjectionContext(() => guard({ data } as unknown as ActivatedRouteSnapshot, { url } as RouterStateSnapshot));

  it('authGuard sends anonymous users to login with a return URL', () => {
    const result = run(authGuard) as UrlTree;
    expect(TestBed.inject(Router).serializeUrl(result)).toBe('/login?returnUrl=%2Fadmin%2Fusers');
  });

  it('authGuard sends a user who must set up MFA to the account page', () => {
    authenticated.set(true);
    currentUser = { mfaSetupRequired: true };
    expect((run(authGuard, {}, '/matters') as UrlTree).toString()).toBe('/account');
    expect(run(authGuard, {}, '/account')).toBe(true);
  });

  it('authGuard lets signed-in users through', () => {
    authenticated.set(true);
    expect(run(authGuard)).toBe(true);
  });

  it('guestGuard bounces signed-in users away from the login page', () => {
    expect(run(guestGuard)).toBe(true);
    authenticated.set(true);
    expect(TestBed.inject(Router).serializeUrl(run(guestGuard) as UrlTree)).toBe('/');
  });

  it('guestGuard sends a signed-in client with portal access only to the portal', () => {
    authenticated.set(true);
    allowed = ['PORTAL_ACCESS'];
    expect(TestBed.inject(Router).serializeUrl(run(guestGuard) as UrlTree)).toBe('/portal');
  });

  it('permissionGuard requires at least one listed permission', () => {
    expect(TestBed.inject(Router).serializeUrl(run(permissionGuard, { permissions: ['USER_READ'] }) as UrlTree)).toBe('/');
    allowed = ['USER_READ'];
    expect(run(permissionGuard, { permissions: ['USER_READ', 'ROLE_MANAGE'] })).toBe(true);
    expect(run(permissionGuard, {})).toBe(true);
  });
});

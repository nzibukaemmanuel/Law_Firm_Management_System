import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';

/** Navigation convenience only. The backend authorizes every request independently. */
export const authGuard: CanActivateFn = (_route, state) => {
  const auth = inject(AuthService);
  const router = inject(Router);
  if (!auth.isAuthenticated()) return router.createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });
  // A partner or administrator who has not set up MFA can only reach the account page, where they do it.
  if (auth.user()?.mfaSetupRequired && !state.url.startsWith('/account')) return router.createUrlTree(['/account']);
  return true;
};

export const guestGuard: CanActivateFn = () =>
  inject(AuthService).isAuthenticated() ? inject(Router).createUrlTree(['/']) : true;

/** Route data: { permissions: ['A','B'] } means the user needs at least one of them. */
export const permissionGuard: CanActivateFn = (route) =>
  inject(AuthService).hasAny(route.data['permissions'] as string[] | undefined) ? true : inject(Router).createUrlTree(['/']);
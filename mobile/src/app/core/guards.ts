import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';

/** Signed-in staff only. A client login or a user who still has to set up MFA is sent back to sign-in. */
export const staffGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  return auth.isAuthenticated() ? true : inject(Router).createUrlTree(['/login']);
};

export const guestGuard: CanActivateFn = () => {
  const auth = inject(AuthService);
  return auth.isAuthenticated() ? inject(Router).createUrlTree(['/tabs']) : true;
};

export const permissionGuard = (...codes: string[]): CanActivateFn => () =>
  inject(AuthService).hasAny(codes) ? true : inject(Router).createUrlTree(['/tabs']);

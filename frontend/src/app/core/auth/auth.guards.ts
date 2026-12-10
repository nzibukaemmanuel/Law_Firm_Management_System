import { inject } from '@angular/core';
import { CanActivateFn, Router } from '@angular/router';
import { AuthService } from './auth.service';

/** Navigation convenience only. The backend authorizes every request independently. */
export const authGuard: CanActivateFn = (_route, state) =>
  inject(AuthService).isAuthenticated()
    ? true
    : inject(Router).createUrlTree(['/login'], { queryParams: { returnUrl: state.url } });

export const guestGuard: CanActivateFn = () =>
  inject(AuthService).isAuthenticated() ? inject(Router).createUrlTree(['/']) : true;

/** Route data: { permissions: ['A','B'] } means the user needs at least one of them. */
export const permissionGuard: CanActivateFn = (route) =>
  inject(AuthService).hasAny(route.data['permissions'] as string[] | undefined) ? true : inject(Router).createUrlTree(['/']);
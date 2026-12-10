import { Routes } from '@angular/router';
import { authGuard, guestGuard, permissionGuard } from './core/auth/auth.guards';

export const routes: Routes = [
  { path: 'login', canActivate: [guestGuard], loadComponent: () => import('./features/auth/login').then((m) => m.Login) },
  { path: 'forgot-password', loadComponent: () => import('./features/auth/forgot-password').then((m) => m.ForgotPassword) },
  { path: 'reset-password', loadComponent: () => import('./features/auth/reset-password').then((m) => m.ResetPassword) },
  {
    path: '',
    canActivate: [authGuard],
    loadComponent: () => import('./features/shell/shell').then((m) => m.Shell),
    children: [
      { path: '', pathMatch: 'full', loadComponent: () => import('./features/shell/overview').then((m) => m.Overview) },
      { path: 'account', loadComponent: () => import('./features/account/account').then((m) => m.Account) },
      {
        path: 'admin/users', canActivate: [permissionGuard], data: { permissions: ['USER_READ'] },
        loadComponent: () => import('./features/admin/users').then((m) => m.Users),
      },
      {
        path: 'admin/roles', canActivate: [permissionGuard], data: { permissions: ['USER_READ', 'ROLE_MANAGE'] },
        loadComponent: () => import('./features/admin/roles').then((m) => m.Roles),
      },
    ],
  },
  { path: '**', redirectTo: '' },
];

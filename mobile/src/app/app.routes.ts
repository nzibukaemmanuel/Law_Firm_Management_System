import { Routes } from '@angular/router';
import { guestGuard, permissionGuard, staffGuard } from './core/guards';

export const routes: Routes = [
  { path: 'login', canActivate: [guestGuard], loadComponent: () => import('./features/login/login.page').then((m) => m.LoginPage) },
  {
    path: 'tabs',
    canActivate: [staffGuard],
    loadComponent: () => import('./features/tabs/tabs.page').then((m) => m.TabsPage),
    children: [
      { path: 'calendar', canActivate: [permissionGuard('CALENDAR_READ')], loadComponent: () => import('./features/calendar/calendar.page').then((m) => m.CalendarPage) },
      { path: 'tasks', canActivate: [permissionGuard('TASK_READ')], loadComponent: () => import('./features/tasks/tasks.page').then((m) => m.TasksPage) },
      { path: 'matters', canActivate: [permissionGuard('MATTER_READ', 'MATTER_READ_ALL')], loadComponent: () => import('./features/matters/matters.page').then((m) => m.MattersPage) },
      { path: 'matters/:id', canActivate: [permissionGuard('MATTER_READ', 'MATTER_READ_ALL')], loadComponent: () => import('./features/matters/matter-detail.page').then((m) => m.MatterDetailPage) },
      { path: 'time', canActivate: [permissionGuard('MATTER_WRITE')], loadComponent: () => import('./features/time/time.page').then((m) => m.TimePage) },
      { path: 'more', loadComponent: () => import('./features/more/more.page').then((m) => m.MorePage) },
      { path: '', pathMatch: 'full', redirectTo: 'more' },
    ],
  },
  { path: '', pathMatch: 'full', redirectTo: 'tabs' },
  { path: '**', redirectTo: 'tabs' },
];

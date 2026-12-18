import { Routes } from '@angular/router';
import { authGuard, guestGuard, permissionGuard } from './core/auth/auth.guards';

const perm = (...permissions: string[]) => ({ canActivate: [permissionGuard], data: { permissions } });

export const routes: Routes = [
  { path: 'login', canActivate: [guestGuard], loadComponent: () => import('./features/auth/login').then((m) => m.Login) },
  { path: 'forgot-password', loadComponent: () => import('./features/auth/forgot-password').then((m) => m.ForgotPassword) },
  { path: 'reset-password', loadComponent: () => import('./features/auth/reset-password').then((m) => m.ResetPassword) },
  {
    path: '',
    canActivate: [authGuard],
    loadComponent: () => import('./features/shell/shell').then((m) => m.Shell),
    children: [
      { path: '', pathMatch: 'full', loadComponent: () => import('./features/dashboard/dashboard').then((m) => m.DashboardPage) },
      { path: 'access', loadComponent: () => import('./features/shell/overview').then((m) => m.Overview) },
      { path: 'account', loadComponent: () => import('./features/account/account').then((m) => m.Account) },

      { path: 'clients', ...perm('CLIENT_READ'), loadComponent: () => import('./features/clients/clients-list').then((m) => m.ClientsList) },
      { path: 'clients/import', ...perm('CLIENT_IMPORT'), loadComponent: () => import('./features/clients/client-import').then((m) => m.ClientImportPage) },
      { path: 'clients/:id', ...perm('CLIENT_READ'), loadComponent: () => import('./features/clients/client-detail').then((m) => m.ClientDetailPage) },

      { path: 'conflicts', ...perm('CONFLICT_CHECK', 'CONFLICT_REVIEW'), loadComponent: () => import('./features/conflicts/conflicts').then((m) => m.ConflictsPage) },

      { path: 'matters', ...perm('MATTER_READ', 'MATTER_READ_ALL'), loadComponent: () => import('./features/matters/matters-list').then((m) => m.MattersList) },
      { path: 'matters/new', ...perm('MATTER_WRITE'), loadComponent: () => import('./features/matters/matter-form').then((m) => m.MatterForm) },
      { path: 'matters/:id', ...perm('MATTER_READ', 'MATTER_READ_ALL'), loadComponent: () => import('./features/matters/matter-detail').then((m) => m.MatterDetailPage) },

      { path: 'calendar', ...perm('CALENDAR_READ'), loadComponent: () => import('./features/calendar/calendar-page').then((m) => m.CalendarPage) },
      { path: 'billing/day-end', ...perm('BILLING_READ'), loadComponent: () => import('./features/billing/day-end-page').then((m) => m.DayEndPage) },
      { path: 'billing', ...perm('BILLING_READ'), loadComponent: () => import('./features/billing/billing-page').then((m) => m.BillingPage) },
      { path: 'portal', ...perm('PORTAL_ACCESS'), loadComponent: () => import('./features/portal/portal-page').then((m) => m.PortalPage) },
      { path: 'reports/scheduled', ...perm('REPORT_OPERATIONS', 'REPORT_FINANCE', 'REPORT_STAFF'), loadComponent: () => import('./features/reports/scheduled-reports-page').then((m) => m.ScheduledReportsPage) },
      { path: 'reports', ...perm('REPORT_OPERATIONS', 'REPORT_FINANCE', 'REPORT_STAFF'), loadComponent: () => import('./features/reports/reports-page').then((m) => m.ReportsPage) },
      { path: 'portal-requests', ...perm('PORTAL_MANAGE', 'PAYMENT_RECORD'), loadComponent: () => import('./features/portal/portal-requests-page').then((m) => m.PortalRequestsPage) },
      { path: 'privacy', ...perm('PRIVACY_MANAGE'), loadComponent: () => import('./features/privacy/data-requests-page').then((m) => m.DataRequestsPage) },
      { path: 'tasks', ...perm('TASK_READ'), loadComponent: () => import('./features/tasks/tasks-page').then((m) => m.TasksPage) },
      { path: 'documents', ...perm('DOCUMENT_READ'), loadComponent: () => import('./features/documents/documents-page').then((m) => m.DocumentsPage) },

      { path: 'admin/users', ...perm('USER_READ'), loadComponent: () => import('./features/admin/users').then((m) => m.Users) },
      { path: 'leave', ...perm('LEAVE_REQUEST'), loadComponent: () => import('./features/leave/leave-page').then((m) => m.LeavePage) },
      { path: 'retention', ...perm('RETENTION_MANAGE'), loadComponent: () => import('./features/retention/retention-page').then((m) => m.RetentionPage) },
      { path: 'trust', ...perm('TRUST_READ'), loadComponent: () => import('./features/trust/trust-page').then((m) => m.TrustPage) },
      { path: 'approvals', ...perm('APPROVAL_DECIDE', 'BILLING_WRITE', 'PAYMENT_RECORD'), loadComponent: () => import('./features/approvals/approvals-page').then((m) => m.ApprovalsPage) },
      { path: 'admin/leave-settings', ...perm('SETTINGS_MANAGE'), loadComponent: () => import('./features/admin/leave-settings').then((m) => m.LeaveSettings) },
      { path: 'admin/status', ...perm('SETTINGS_MANAGE'), loadComponent: () => import('./features/admin/system-status').then((m) => m.SystemStatus) },
      { path: 'admin/sms', ...perm('SETTINGS_MANAGE'), loadComponent: () => import('./features/admin/sms-admin').then((m) => m.SmsAdmin) },
      { path: 'admin/firm', ...perm('SETTINGS_MANAGE'), loadComponent: () => import('./features/admin/firm-profile').then((m) => m.FirmProfile) },
      { path: 'admin/letters', ...perm('SETTINGS_MANAGE'), loadComponent: () => import('./features/admin/letter-templates').then((m) => m.LetterTemplates) },
      { path: 'admin/checklists', ...perm('SETTINGS_MANAGE'), loadComponent: () => import('./features/admin/checklists-admin').then((m) => m.ChecklistsAdmin) },
      { path: 'admin/email', ...perm('SETTINGS_MANAGE'), loadComponent: () => import('./features/admin/email-check').then((m) => m.EmailCheck) },
      { path: 'admin/audit', ...perm('AUDIT_READ'), loadComponent: () => import('./features/admin/audit-trail').then((m) => m.AuditTrail) },
      { path: 'admin/quarantine', ...perm('SETTINGS_MANAGE'), loadComponent: () => import('./features/admin/quarantine').then((m) => m.Quarantine) },
      { path: 'admin/roles', ...perm('USER_READ', 'ROLE_MANAGE'), loadComponent: () => import('./features/admin/roles').then((m) => m.Roles) },
    ],
  },
  { path: '**', redirectTo: '' },
];

import { Component, computed, inject, signal } from '@angular/core';
import { Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { NotificationBell } from '../notifications/notification-bell';

interface NavItem { label: string; path: string; any: string[]; exact?: boolean; group: string; }

/** Only items for which the user holds at least one permission are shown (UX only; the API enforces access). */
const NAV: NavItem[] = [
  { label: 'Dashboard', path: '/', any: ['DASHBOARD_VIEW'], exact: true, group: 'Workspace' },
  { label: 'My portal', path: '/portal', any: ['PORTAL_ACCESS'], group: 'Workspace' },
  { label: 'Clients', path: '/clients', any: ['CLIENT_READ'], group: 'Practice' },
  { label: 'Conflict checks', path: '/conflicts', any: ['CONFLICT_CHECK', 'CONFLICT_REVIEW'], group: 'Practice' },
  { label: 'Matters', path: '/matters', any: ['MATTER_READ', 'MATTER_READ_ALL'], group: 'Practice' },
  { label: 'Documents', path: '/documents', any: ['DOCUMENT_READ'], group: 'Practice' },
  { label: 'Calendar', path: '/calendar', any: ['CALENDAR_READ'], group: 'Work' },
  { label: 'Leave', path: '/leave', any: ['LEAVE_REQUEST'], group: 'Work' },
  { label: 'Tasks', path: '/tasks', any: ['TASK_READ'], group: 'Work' },
  { label: 'Billing', path: '/billing', any: ['BILLING_READ'], group: 'Finance' },
  { label: 'Reports', path: '/reports', any: ['REPORT_OPERATIONS', 'REPORT_FINANCE', 'REPORT_STAFF'], group: 'Finance' },
  { label: 'Client requests', path: '/portal-requests', any: ['PORTAL_MANAGE'], group: 'Practice' },
  { label: 'Data requests', path: '/privacy', any: ['PRIVACY_MANAGE'], group: 'Administration' },
  { label: 'Users', path: '/admin/users', any: ['USER_READ'], group: 'Administration' },
  { label: 'Roles & permissions', path: '/admin/roles', any: ['USER_READ', 'ROLE_MANAGE'], group: 'Administration' },
  { label: 'Quarantined files', path: '/admin/quarantine', any: ['SETTINGS_MANAGE'], group: 'Administration' },
  { label: 'My access', path: '/access', any: [], group: 'Account' },
  { label: 'Account & security', path: '/account', any: [], group: 'Account' },
];

@Component({
  selector: 'lx-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, NotificationBell],
  template: `
    <div class="min-h-screen lg:grid lg:grid-cols-[16rem_1fr]">
      <aside class="bg-navy text-white lg:sticky lg:top-0 lg:block lg:h-screen" [class.hidden]="!menuOpen()">
        <div class="px-4 pb-3 pt-4"><div class="rounded-xl bg-white px-3 py-2"><img src="brand/lexora-logo-wide.png" alt="LEXORA Law Firm Management System" class="h-auto w-full" /></div></div>
        <nav class="px-3 pb-6" aria-label="Main">
          @for (g of groups(); track g.name) {
            <p class="mt-5 px-3 text-xs font-semibold uppercase tracking-wider text-white/40">{{ g.name }}</p>
            @for (item of g.items; track item.path) {
              <a [routerLink]="item.path" routerLinkActive="bg-white/10 text-gold" [routerLinkActiveOptions]="{ exact: !!item.exact }"
                 class="mt-1 block rounded-lg px-3 py-2 text-sm text-white/80 transition hover:bg-white/5 hover:text-white"
                 (click)="menuOpen.set(false)">{{ item.label }}</a>
            }
          }
        </nav>
      </aside>

      <div class="flex min-w-0 flex-col">
        <header class="flex h-16 items-center justify-between border-b border-navy/10 bg-white px-4 sm:px-8">
          <button class="lx-btn-ghost lg:hidden" type="button" (click)="menuOpen.set(!menuOpen())" [attr.aria-expanded]="menuOpen()">Menu</button>
          <span class="hidden lg:block"></span>
          <div class="flex items-center gap-3">
            <lx-notification-bell />
            <div class="text-right leading-tight">
              <p class="text-sm font-medium text-navy">{{ user()?.fullName }}</p>
              <p class="text-xs text-navy/60">{{ roleLabel() }}</p>
            </div>
            <button class="lx-btn-ghost" type="button" (click)="signOut()">Sign out</button>
          </div>
        </header>
        <main class="flex-1 p-4 sm:p-8"><router-outlet /></main>
      </div>
    </div>
  `,
})
export class Shell {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected readonly user = this.auth.user;
  protected readonly menuOpen = signal(false);
  protected readonly roleLabel = computed(() => (this.user()?.roles ?? []).map((r) => r.replace(/_/g, ' ').toLowerCase()).join(', '));
  protected readonly groups = computed(() => {
    this.user(); // re-evaluate when the profile changes
    const visible = NAV.filter((n) => this.auth.hasAny(n.any));
    return [...new Set(visible.map((n) => n.group))].map((name) => ({ name, items: visible.filter((n) => n.group === name) }));
  });

  protected signOut(): void {
    this.auth.logout().subscribe(() => this.router.navigate(['/login']));
  }
}

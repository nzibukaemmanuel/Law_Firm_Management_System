import { Component, DestroyRef, ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { NavigationEnd, Router, RouterLink, RouterLinkActive, RouterOutlet } from '@angular/router';
import { filter } from 'rxjs';
import { AuthService } from '../../core/auth/auth.service';
import { Icon, IconName } from '../../core/ui/icon';
import { RowAction, RowMenu } from '../../core/ui/row-menu';
import { I18n, LANGS, Lang, TPipe } from '../../core/i18n/i18n';
import { NotificationBell } from '../notifications/notification-bell';
import { GlobalSearch } from './global-search';

interface NavItem { label: string; path: string; any: string[]; icon: IconName; exact?: boolean; group: string; }

/** Only items for which the user holds at least one permission are shown (UX only; the API enforces access). */
const NAV: NavItem[] = [
  { label: 'Dashboard', path: '/', any: ['DASHBOARD_VIEW'], icon: 'dashboard', exact: true, group: 'Workspace' },
  { label: 'My portal', path: '/portal', any: ['PORTAL_ACCESS'], icon: 'home', group: 'Workspace' },
  { label: 'Clients', path: '/clients', any: ['CLIENT_READ'], icon: 'users', group: 'Practice' },
  { label: 'Conflict checks', path: '/conflicts', any: ['CONFLICT_CHECK', 'CONFLICT_REVIEW'], icon: 'scale', group: 'Practice' },
  { label: 'Matters', path: '/matters', any: ['MATTER_READ', 'MATTER_READ_ALL'], icon: 'briefcase', group: 'Practice' },
  { label: 'Documents', path: '/documents', any: ['DOCUMENT_READ'], icon: 'folder', group: 'Practice' },
  { label: 'Calendar', path: '/calendar', any: ['CALENDAR_READ'], icon: 'calendar', group: 'Work' },
  { label: 'Leave', path: '/leave', any: ['LEAVE_REQUEST'], icon: 'sun', group: 'Work' },
  { label: 'Approvals', path: '/approvals', any: ['APPROVAL_DECIDE', 'BILLING_WRITE', 'PAYMENT_RECORD'], icon: 'check', group: 'Finance' },
  { label: 'Tasks', path: '/tasks', any: ['TASK_READ'], icon: 'tasks', group: 'Work' },
  { label: 'Billing', path: '/billing', any: ['BILLING_READ'], icon: 'receipt', group: 'Finance' },
  { label: 'Day-end close', path: '/billing/day-end', any: ['BILLING_READ'], icon: 'coins', group: 'Finance' },
  { label: 'Trust accounts', path: '/trust', any: ['TRUST_READ'], icon: 'lock', group: 'Finance' },
  { label: 'Reports', path: '/reports', any: ['REPORT_OPERATIONS', 'REPORT_FINANCE', 'REPORT_STAFF'], icon: 'chart', group: 'Finance' },
  { label: 'Client requests', path: '/portal-requests', any: ['PORTAL_MANAGE', 'PAYMENT_RECORD'], icon: 'inbox', group: 'Practice' },
  { label: 'Retention review', path: '/retention', any: ['RETENTION_MANAGE'], icon: 'archive', group: 'Administration' },
  { label: 'Data requests', path: '/privacy', any: ['PRIVACY_MANAGE'], icon: 'shield', group: 'Administration' },
  { label: 'Users', path: '/admin/users', any: ['USER_READ'], icon: 'user', group: 'Administration' },
  { label: 'Roles & permissions', path: '/admin/roles', any: ['USER_READ', 'ROLE_MANAGE'], icon: 'key', group: 'Administration' },
  { label: 'System status', path: '/admin/status', any: ['SETTINGS_MANAGE'], icon: 'shield', group: 'Administration' },
  { label: 'Email delivery', path: '/admin/email', any: ['SETTINGS_MANAGE'], icon: 'mail', group: 'Administration' },
  { label: 'Audit trail', path: '/admin/audit', any: ['AUDIT_READ'], icon: 'shield', group: 'Administration' },
  { label: 'Quarantined files', path: '/admin/quarantine', any: ['SETTINGS_MANAGE'], icon: 'alert', group: 'Administration' },
  { label: 'My access', path: '/access', any: [], icon: 'lock', group: 'Account' },
  { label: 'Account & security', path: '/account', any: [], icon: 'user', group: 'Account' },
];

const ADMIN_SETTINGS: { perms: string[]; action: RowAction }[] = [
  { perms: ['USER_READ'], action: { id: 'users', label: 'Users', icon: 'users', link: '/admin/users' } },
  { perms: ['USER_READ', 'ROLE_MANAGE'], action: { id: 'roles', label: 'Roles & permissions', icon: 'key', link: '/admin/roles' } },
  { perms: ['SETTINGS_MANAGE'], action: { id: 'leave-settings', label: 'Leave settings', icon: 'sun', link: '/admin/leave-settings' } },
  { perms: ['SETTINGS_MANAGE'], action: { id: 'status', label: 'System status', icon: 'shield', link: '/admin/status' } },
  { perms: ['SETTINGS_MANAGE'], action: { id: 'email', label: 'Email delivery', icon: 'mail', link: '/admin/email' } },
  { perms: ['SETTINGS_MANAGE'], action: { id: 'sms', label: 'Text messages', icon: 'mail', link: '/admin/sms' } },
  { perms: ['SETTINGS_MANAGE'], action: { id: 'firm', label: 'Firm profile', icon: 'home', link: '/admin/firm' } },
  { perms: ['SETTINGS_MANAGE'], action: { id: 'letters', label: 'Letter templates', icon: 'folder', link: '/admin/letters' } },
  { perms: ['SETTINGS_MANAGE'], action: { id: 'checklists', label: 'Matter checklists', icon: 'tasks', link: '/admin/checklists' } },
  { perms: ['SETTINGS_MANAGE'], action: { id: 'quarantine', label: 'Quarantined files', icon: 'alert', link: '/admin/quarantine' } },
  { perms: ['PRIVACY_MANAGE'], action: { id: 'privacy', label: 'Data requests', icon: 'shield', link: '/privacy' } },
];

const COLLAPSED_KEY = 'lexora.sidebar.collapsed';
const DESKTOP = '(min-width: 1024px)';

@Component({
  selector: 'lx-shell',
  imports: [RouterOutlet, RouterLink, RouterLinkActive, NotificationBell, GlobalSearch, Icon, RowMenu, TPipe],
  host: { '(document:keydown.escape)': 'menuOpen.set(false)' },
  template: `
    <!-- Skip links: hidden until the first one is reached with Tab, then they show together as one bar. -->
    <div role="group" [attr.aria-label]="'Skip links' | t" (focusin)="scanPage()"
         class="sr-only z-50 focus-within:not-sr-only focus-within:fixed focus-within:left-4 focus-within:top-4 focus-within:flex focus-within:flex-wrap focus-within:gap-2 focus-within:rounded-xl focus-within:bg-white focus-within:p-2 focus-within:shadow-lg">
      <a href="#main-content" [class]="skipClass" (click)="skipTo($event, 'main')">{{ 'Skip to main content' | t }}</a>
      @if (!drawerHidden()) { <a href="#main-nav" [class]="skipClass" (click)="skipTo($event, 'nav')">{{ 'Skip to navigation' | t }}</a> }
      @if (page().search) { <a href="#main-content" [class]="skipClass" (click)="skipTo($event, 'search')">{{ 'Skip to search' | t }}</a> }
      @if (page().table) { <a href="#main-content" [class]="skipClass" (click)="skipTo($event, 'table')">{{ 'Skip to table' | t }}</a> }
      <a href="#main-content" [class]="skipClass" (click)="skipTo($event, 'account')">{{ 'Skip to account and settings' | t }}</a>
    </div>

    <div class="min-h-screen transition-[grid-template-columns] duration-200 lg:grid motion-reduce:transition-none"
         [class]="rail() ? 'lg:grid-cols-[4.5rem_1fr]' : 'lg:grid-cols-[16rem_1fr]'">

      @if (menuOpen()) {
        <div class="fixed inset-0 z-30 bg-navy/50 lg:hidden" aria-hidden="true" (click)="menuOpen.set(false)"></div>
      }

      <aside id="sidebar" class="fixed inset-y-0 left-0 z-40 flex w-64 flex-col bg-navy text-white transition-transform duration-200 motion-reduce:transition-none lg:sticky lg:top-0 lg:z-auto lg:h-screen lg:w-auto lg:translate-x-0"
             [class.translate-x-0]="menuOpen()" [class.-translate-x-full]="!menuOpen()" [attr.inert]="drawerHidden() ? '' : null">
        <div class="flex h-16 shrink-0 items-center border-b border-navy/10 bg-white" [class]="rail() ? 'justify-center px-2' : 'px-4'">
          @if (rail()) {
            <img src="brand/lexora-icon.png" alt="LEXORA" class="h-10 w-10 rounded-lg" />
          } @else {
            <img src="brand/lexora-logo-wide.png" alt="LEXORA Law Firm Management System" class="h-11 w-auto" />
          }
          <button type="button" class="ml-auto rounded-lg p-2 text-navy hover:bg-soft lg:hidden" [attr.aria-label]="'Close menu' | t" (click)="menuOpen.set(false)">
            <lx-icon name="close" />
          </button>
        </div>

        <nav id="main-nav" class="flex-1 overflow-y-auto px-3 pb-4 pt-2" [attr.aria-label]="'Main' | t">
          @for (g of groups(); track g.name; let first = $first) {
            @if (rail()) {
              @if (!first) { <hr class="mx-2 my-3 border-white/10" /> }
            } @else {
              <p class="px-3 text-xs font-semibold uppercase tracking-wider text-white/60" [class]="first ? 'mt-2' : 'mt-5'">{{ g.name | t }}</p>
            }
            <ul class="mt-1 space-y-1">
              @for (item of g.items; track item.path) {
                <li>
                  <a [routerLink]="item.path" routerLinkActive="bg-white/10 text-gold" #rla="routerLinkActive"
                     [routerLinkActiveOptions]="{ exact: !!item.exact }" [attr.aria-current]="rla.isActive ? 'page' : null"
                     [attr.title]="rail() ? (item.label | t) : null" [attr.aria-label]="rail() ? (item.label | t) : null"
                     class="group flex items-center gap-3 rounded-lg py-2 text-sm text-white/85 transition hover:bg-white/5 hover:text-white focus-visible:outline-2 focus-visible:outline-gold"
                     [class]="rail() ? 'justify-center px-2' : 'px-3'" (click)="menuOpen.set(false)">
                    <lx-icon [name]="item.icon" />
                    @if (!rail()) { <span class="truncate">{{ item.label | t }}</span> }
                  </a>
                </li>
              }
            </ul>
          }
        </nav>

        <div class="hidden shrink-0 border-t border-white/10 p-3 lg:block">
          <button type="button" (click)="toggleRail()" [attr.aria-expanded]="!collapsed()" aria-controls="sidebar"
                  [attr.aria-label]="(collapsed() ? 'Expand sidebar' : 'Collapse sidebar') | t" [attr.title]="(collapsed() ? 'Expand sidebar' : 'Collapse sidebar') | t"
                  class="flex w-full items-center gap-3 rounded-lg py-2 text-sm text-white/85 transition hover:bg-white/5 hover:text-white focus-visible:outline-2 focus-visible:outline-gold"
                  [class]="rail() ? 'justify-center px-2' : 'px-3'">
            <lx-icon [name]="collapsed() ? 'expand' : 'collapse'" />
            @if (!rail()) { <span>{{ 'Collapse' | t }}</span> }
          </button>
        </div>
      </aside>

      <div class="flex min-w-0 flex-col">
        <header class="sticky top-0 z-20 flex h-16 items-center justify-between gap-2 border-b border-navy/10 bg-white px-3 sm:px-6 lg:px-8">
          <button class="lx-btn-ghost !px-2.5 lg:hidden" type="button" (click)="menuOpen.set(!menuOpen())" aria-controls="sidebar"
                  [attr.aria-expanded]="menuOpen()" [attr.aria-label]="'Open menu' | t">
            <lx-icon name="menu" />
          </button>
          <div class="min-w-0 flex-1"><lx-global-search /></div>
          <div class="flex min-w-0 items-center gap-2 sm:gap-3">
            <lx-notification-bell />
            <div class="hidden min-w-0 text-right leading-tight sm:block">
              <p class="truncate text-sm font-medium text-navy">{{ user()?.fullName }}</p>
              <p class="truncate text-xs text-navy/70">{{ roleLabel() | t }}</p>
            </div>
            <lx-row-menu icon="settings" [width]="288" [label]="'Settings' | t" [header]="profile()" [actions]="settings()" (selected)="onSetting($event)"
                         triggerClass="lx-btn-ghost !px-2.5" />
          </div>
        </header>
        <main id="main-content" #main tabindex="-1" class="flex-1 p-4 outline-none sm:p-6 lg:p-8"><router-outlet /></main>
      </div>
    </div>
  `,
})
export class Shell {
  private readonly auth = inject(AuthService);
  private readonly i18n = inject(I18n);
  private readonly router = inject(Router);
  private readonly main = viewChild<ElementRef<HTMLElement>>('main');
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  protected readonly skipClass = 'rounded-lg bg-gold px-4 py-2 text-sm font-semibold text-navy focus:outline-none focus:ring-2 focus:ring-navy';
  /** Which page-specific skip links make sense here: only offered when the page has a search box or a table. */
  protected readonly page = signal({ search: false, table: false });
  protected readonly user = this.auth.user;
  protected readonly menuOpen = signal(false);
  protected readonly collapsed = signal(readCollapsed());
  private readonly desktop = signal(isDesktop());
  /** The icon-only rail applies on wide screens; the small-screen drawer is always full width. */
  protected readonly rail = computed(() => this.collapsed() && this.desktop());
  /** On small screens the closed drawer is off-canvas, so keep it out of the tab order and the accessibility tree. */
  protected readonly drawerHidden = computed(() => !this.desktop() && !this.menuOpen());
  protected readonly roleLabel = computed(() => (this.user()?.roles ?? []).map((r) => r.replace(/_/g, ' ').toLowerCase()).join(', '));
  protected readonly groups = computed(() => {
    this.user(); // re-evaluate when the profile changes
    const visible = NAV.filter((n) => this.auth.hasAny(n.any));
    return [...new Set(visible.map((n) => n.group))].map((name) => ({ name, items: visible.filter((n) => n.group === name) }));
  });

  /** The settings menu: account, access, administration (by permission), display and sign-out. */
  protected readonly settings = computed<RowAction[]>(() => {
    this.user();
    const t = (s: string): string => this.i18n.t(s); // reads the language signal, so the menu follows the language
    const list: RowAction[] = [
      { id: 'account', label: t('Account & security'), icon: 'user', link: '/account' },
      { id: 'access', label: t('My access'), icon: 'lock', link: '/access' },
    ];
    const admin = ADMIN_SETTINGS.filter((a) => this.auth.hasAny(a.perms)).map((a) => ({ ...a.action, label: t(a.action.label) }));
    admin.forEach((a, i) => list.push(i === 0 ? { ...a, separator: true } : a));
    // language: names stay in their own language so anyone can find theirs
    LANGS.forEach((l, i) => list.push({ id: 'lang-' + l.code, label: l.label + (this.i18n.lang() === l.code ? ' ✓' : ''), icon: 'settings', separator: i === 0 }));
    list.push({ id: 'rail', label: t(this.collapsed() ? 'Expand sidebar' : 'Collapse sidebar'), icon: this.collapsed() ? 'expand' : 'collapse', separator: true });
    list.push({ id: 'signout', label: t('Sign out'), icon: 'logout', separator: true, danger: true });
    return list;
  });

  protected readonly profile = computed(() => { const u = this.user(); return u ? { name: u.fullName, detail: u.email } : null; });

  protected onSetting(id: string): void {
    if (id.startsWith('lang-')) this.i18n.set(id.slice(5) as Lang);
    if (id === 'rail') this.toggleRail();
    if (id === 'signout') this.signOut();
  }

  constructor() {
    const media = typeof matchMedia === 'function' ? matchMedia(DESKTOP) : null;
    const onChange = (e: MediaQueryListEvent): void => { this.desktop.set(e.matches); if (e.matches) this.menuOpen.set(false); };
    media?.addEventListener('change', onChange);
    // After navigating, move focus to the page so keyboard and screen-reader users start at the new content.
    const nav = this.router.events.pipe(filter((e): e is NavigationEnd => e instanceof NavigationEnd)).subscribe(() => {
      this.main()?.nativeElement.focus({ preventScroll: true });
      // the new page is drawn just after navigation, and its data a little later: look twice
      setTimeout(() => this.scanPage(), 0);
      setTimeout(() => this.scanPage(), 600);
    });
    inject(DestroyRef).onDestroy(() => { media?.removeEventListener('change', onChange); nav.unsubscribe(); });
  }

  protected toggleRail(): void {
    const next = !this.collapsed();
    this.collapsed.set(next);
    try { localStorage.setItem(COLLAPSED_KEY, next ? '1' : '0'); } catch { /* storage unavailable: keep it for this visit only */ }
  }

  /** Looks at the current page for things worth a skip link. Also runs when the skip links get focus. */
  protected scanPage(): void {
    const host = this.host.nativeElement;
    const next = { search: !!host.querySelector('main lx-table-search input'), table: !!host.querySelector('main table') };
    const now = this.page();
    if (next.search !== now.search || next.table !== now.table) this.page.set(next);
  }

  /** Moves focus to the chosen part of the page. (A plain #fragment link would fight the router's <base href>.) */
  protected skipTo(event: Event, where: 'main' | 'nav' | 'search' | 'table' | 'account'): void {
    event.preventDefault();
    const host = this.host.nativeElement;
    let target: HTMLElement | null | undefined;
    switch (where) {
      case 'main': target = this.main()?.nativeElement; break;
      case 'nav': target = host.querySelector<HTMLElement>('#main-nav a'); break;
      case 'search': target = host.querySelector<HTMLElement>('main lx-table-search input'); break;
      case 'table':
        // the first thing in the table that can be used, so Tab carries on from there; otherwise the table itself
        target = host.querySelector<HTMLElement>('main table :is(a[href], button, input, select, [tabindex="0"])');
        if (!target) {
          target = host.querySelector<HTMLElement>('main table');
          target?.setAttribute('tabindex', '-1');
        }
        break;
      case 'account': target = host.querySelector<HTMLElement>('header lx-row-menu button'); break;
    }
    (target ?? this.main()?.nativeElement)?.focus();
  }

  protected signOut(): void {
    this.auth.logout().subscribe(() => this.router.navigate(['/login']));
  }
}

function isDesktop(): boolean {
  return typeof matchMedia === 'function' ? matchMedia(DESKTOP).matches : true;
}

function readCollapsed(): boolean {
  try { return localStorage.getItem(COLLAPSED_KEY) === '1'; } catch { return false; }
}

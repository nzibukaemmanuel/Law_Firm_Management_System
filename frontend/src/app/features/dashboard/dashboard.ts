import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { Count, Dashboard } from '../../core/legal-models';
import { Icon, IconName } from '../../core/ui/icon';
import { BarChart } from './bar-chart';

interface FinanceSummary { outstanding: number; overdue: number; collectedThisMonth: number; draftCount: number; issuedCount: number; withheldThisMonth?: number; creditedThisMonth?: number; }
interface QuickAction { label: string; link: string; icon: IconName; any: string[]; }

const ACTIONS: QuickAction[] = [
  { label: 'New matter', link: '/matters/new', icon: 'briefcase', any: ['MATTER_WRITE'] },
  { label: 'Clients', link: '/clients', icon: 'users', any: ['CLIENT_READ'] },
  { label: 'Conflict check', link: '/conflicts', icon: 'scale', any: ['CONFLICT_CHECK'] },
  { label: 'Calendar', link: '/calendar', icon: 'calendar', any: ['CALENDAR_READ'] },
  { label: 'Billing', link: '/billing', icon: 'receipt', any: ['BILLING_READ'] },
  { label: 'Documents', link: '/documents', icon: 'folder', any: ['DOCUMENT_READ'] },
];

const RWF = new Intl.NumberFormat('en-RW', { style: 'currency', currency: 'RWF', maximumFractionDigits: 0 });

@Component({
  selector: 'lx-dashboard',
  imports: [BarChart, DatePipe, RouterLink, Icon],
  template: `
    <section class="mx-auto max-w-6xl" aria-labelledby="dash-title">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div>
          <h1 id="dash-title" class="font-serif text-2xl font-semibold text-navy sm:text-3xl">Welcome, {{ firstName() }}</h1>
          <p class="mt-1 text-sm text-navy/70">
            {{ today | date: 'EEEE, d MMMM y' }} ·
            @if (data()?.firmWide) { Firm-wide overview } @else { Your matters and the clients you can see }
          </p>
        </div>
      </div>

      @if (actions().length) {
        <nav class="mt-5 flex flex-wrap gap-2" aria-label="Quick actions">
          @for (a of actions(); track a.link) {
            <a [routerLink]="a.link" class="lx-btn-ghost bg-white"><lx-icon [name]="a.icon" [size]="18" />{{ a.label }}</a>
          }
        </nav>
      }

      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      @if (loading()) {
        <div class="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-4" aria-busy="true" aria-label="Loading dashboard">
          @for (i of [1, 2, 3, 4]; track i) { <div class="lx-card h-28 animate-pulse motion-reduce:animate-none"></div> }
        </div>
      } @else if (data(); as d) {
        <h2 class="sr-only">Key figures</h2>
        <dl class="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          @if (d.matters; as m) {
            <div class="lx-card flex items-start gap-3">
              <span class="rounded-lg bg-navy/5 p-2.5 text-slate-brand"><lx-icon name="briefcase" /></span>
              <div class="min-w-0"><dt class="text-xs font-semibold uppercase tracking-wide text-navy/70">Open matters</dt>
                <dd class="mt-1 font-serif text-3xl font-semibold text-navy">{{ m.open }}</dd>
                <dd class="text-xs text-navy/70">of {{ m.total }} total</dd></div>
            </div>
            <div class="lx-card flex items-start gap-3">
              <span class="rounded-lg bg-navy/5 p-2.5 text-slate-brand"><lx-icon name="trend" /></span>
              <div class="min-w-0"><dt class="text-xs font-semibold uppercase tracking-wide text-navy/70">Opened, last 30 days</dt>
                <dd class="mt-1 font-serif text-3xl font-semibold text-navy">{{ m.openedLast30Days }}</dd></div>
            </div>
          }
          @if (d.clients; as c) {
            <div class="lx-card flex items-start gap-3">
              <span class="rounded-lg bg-navy/5 p-2.5 text-slate-brand"><lx-icon name="users" /></span>
              <div class="min-w-0"><dt class="text-xs font-semibold uppercase tracking-wide text-navy/70">Active clients</dt>
                <dd class="mt-1 font-serif text-3xl font-semibold text-navy">{{ c.active }}</dd>
                <dd class="text-xs text-navy/70">{{ c.newThisMonth }} new this month</dd></div>
            </div>
          }
          @if (d.conflictsAwaitingReview !== undefined && d.conflictsAwaitingReview !== null) {
            <div class="lx-card relative flex items-start gap-3 transition hover:ring-gold">
              <span class="rounded-lg bg-gold/20 p-2.5 text-gold-dark"><lx-icon name="scale" /></span>
              <div class="min-w-0"><dt class="text-xs font-semibold uppercase tracking-wide text-navy/70">Conflict checks to review</dt>
                <dd class="mt-1 font-serif text-3xl font-semibold text-navy"><a routerLink="/conflicts" class="after:absolute after:inset-0 after:rounded-xl">{{ d.conflictsAwaitingReview }}</a></dd></div>
            </div>
          }
        </dl>

        @if (finance(); as f) {
          <h2 class="mt-8 text-sm font-semibold uppercase tracking-wide text-navy/70">Billing</h2>
          <dl class="mt-3 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
            <div class="lx-card flex items-start gap-3">
              <span class="rounded-lg bg-navy/5 p-2.5 text-slate-brand"><lx-icon name="receipt" /></span>
              <div class="min-w-0"><dt class="text-xs font-semibold uppercase tracking-wide text-navy/70">Outstanding</dt>
                <dd class="mt-1 break-words font-serif text-2xl font-semibold text-navy">{{ money(f.outstanding) }}</dd>
                <dd class="text-xs text-navy/70">{{ f.issuedCount }} issued invoices</dd></div>
            </div>
            <div class="lx-card flex items-start gap-3">
              <span class="rounded-lg bg-danger/10 p-2.5 text-danger"><lx-icon name="clock" /></span>
              <div class="min-w-0"><dt class="text-xs font-semibold uppercase tracking-wide text-navy/70">Overdue</dt>
                <dd class="mt-1 break-words font-serif text-2xl font-semibold" [class.text-danger]="f.overdue > 0">{{ money(f.overdue) }}</dd></div>
            </div>
            <div class="lx-card flex items-start gap-3">
              <span class="rounded-lg bg-success/10 p-2.5 text-success"><lx-icon name="coins" /></span>
              <div class="min-w-0"><dt class="text-xs font-semibold uppercase tracking-wide text-navy/70">Collected this month</dt>
                <dd class="mt-1 break-words font-serif text-2xl font-semibold text-navy">{{ money(f.collectedThisMonth) }}</dd>
                @if ((f.withheldThisMonth ?? 0) > 0) { <p class="text-xs text-navy/70">plus {{ money(f.withheldThisMonth ?? 0) }} tax withheld</p> }</div>
            </div>
            <div class="lx-card relative flex items-start gap-3 transition hover:ring-gold">
              <span class="rounded-lg bg-navy/5 p-2.5 text-slate-brand"><lx-icon name="document" /></span>
              <div class="min-w-0"><dt class="text-xs font-semibold uppercase tracking-wide text-navy/70">Draft invoices</dt>
                <dd class="mt-1 font-serif text-3xl font-semibold text-navy"><a routerLink="/billing" class="after:absolute after:inset-0 after:rounded-xl">{{ f.draftCount }}</a></dd></div>
            </div>
          </dl>
        }

        <div class="mt-6 grid gap-4 lg:grid-cols-2">
          @if (d.matters; as m) {
            <section class="lx-card min-w-0" aria-labelledby="h-status"><h2 id="h-status" class="text-sm font-semibold text-navy">Matters by status</h2>
              <lx-bar-chart class="mt-3 block" label="Matters by status" [items]="m.byStatus" /></section>
            <section class="lx-card min-w-0" aria-labelledby="h-cat"><h2 id="h-cat" class="text-sm font-semibold text-navy">Matters by category</h2>
              <lx-bar-chart class="mt-3 block" label="Matters by category" [items]="m.byCategory" /></section>
          }
          @if (d.clients; as c) {
            <section class="lx-card min-w-0" aria-labelledby="h-clients"><h2 id="h-clients" class="text-sm font-semibold text-navy">Clients by status</h2>
              <lx-bar-chart class="mt-3 block" label="Clients by status" [items]="c.byStatus" /></section>
          }
          @if (d.workload; as w) {
            <section class="lx-card min-w-0" aria-labelledby="h-work"><h2 id="h-work" class="text-sm font-semibold text-navy">Lawyer workload (open matters)</h2>
              <lx-bar-chart class="mt-3 block" label="Open matters per lawyer" [items]="workloadItems()" />
              <p class="mt-2 text-xs text-navy/70">Counts matters where the lawyer is lead or supporting.</p>
              <div class="mt-4 overflow-x-auto"><table class="w-full text-left text-sm" data-testid="workload-table">
                <caption class="sr-only">What each lawyer is carrying</caption>
                <thead><tr class="text-xs uppercase tracking-wide text-navy/70"><th class="py-1 pr-3" scope="col">Lawyer</th><th class="px-2 py-1 text-right" scope="col">Matters</th><th class="px-2 py-1 text-right" scope="col">Open tasks</th><th class="px-2 py-1 text-right" scope="col">Overdue</th><th class="py-1 pl-2 text-right" scope="col">Hearings and deadlines, 14 days</th></tr></thead>
                <tbody>
                  @for (r of w; track r.userId) {
                    <tr class="border-t border-navy/5"><td class="py-1.5 pr-3">{{ r.name }}</td><td class="px-2 text-right tabular-nums">{{ r.leadMatters + r.supportingMatters }}</td><td class="px-2 text-right tabular-nums">{{ r.openTasks ?? 0 }}</td>
                      <td class="px-2 text-right tabular-nums" [class.font-semibold]="(r.overdueTasks ?? 0) > 0" [class.text-danger]="(r.overdueTasks ?? 0) > 0">{{ r.overdueTasks ?? 0 }}</td><td class="py-1.5 pl-2 text-right tabular-nums">{{ r.upcomingDeadlines ?? 0 }}</td></tr>
                  }
                </tbody></table></div></section>
          }
        </div>

        <section class="lx-card mt-4" aria-labelledby="h-activity">
          <h2 id="h-activity" class="flex items-center gap-2 text-sm font-semibold text-navy"><lx-icon name="clock" [size]="18" />Recent matter activity</h2>
          <ul class="mt-3 divide-y divide-navy/5">
            @for (a of d.recentActivity; track a.at + a.matterId) {
              <li class="flex flex-col gap-1 py-2 text-sm sm:flex-row sm:items-center sm:justify-between sm:gap-3">
                <a [routerLink]="['/matters', a.matterId]" class="min-w-0 text-navy hover:text-gold-dark"><span class="font-medium">{{ a.reference }}</span> {{ a.title }}</a>
                <time class="shrink-0 text-xs text-navy/70" [attr.datetime]="a.at">{{ a.at | date: 'medium' }}</time>
              </li>
            } @empty { <li class="py-6 text-center text-sm text-navy/70">No matter activity yet.</li> }
          </ul>
        </section>

        <div class="mt-4 grid gap-4 lg:grid-cols-2">
          @if (d.myTasks; as t) {
            <a routerLink="/tasks" class="lx-card block transition hover:ring-gold" aria-labelledby="h-tasks">
              <h2 id="h-tasks" class="flex items-center gap-2 text-sm font-semibold text-navy"><lx-icon name="tasks" [size]="18" />My tasks</h2>
              <dl class="mt-3 grid grid-cols-3 gap-2 text-center">
                <div><dd class="font-serif text-3xl font-semibold text-navy">{{ t.open }}</dd><dt class="text-xs text-navy/70">Open</dt></div>
                <div><dd class="font-serif text-3xl font-semibold" [class.text-danger]="t.overdue > 0">{{ t.overdue }}</dd><dt class="text-xs text-navy/70">Overdue</dt></div>
                <div><dd class="font-serif text-3xl font-semibold text-navy">{{ t.dueThisWeek }}</dd><dt class="text-xs text-navy/70">Due this week</dt></div>
              </dl></a>
          }
          @if (d.upcoming; as u) {
            <section class="lx-card min-w-0" aria-labelledby="h-next"><h2 id="h-next" class="flex items-center gap-2 text-sm font-semibold text-navy"><lx-icon name="calendar" [size]="18" />Next 7 days</h2>
              <ul class="mt-3 divide-y divide-navy/5 text-sm">
                @for (e of u; track e.id) {
                  <li class="flex flex-col gap-1 py-2 sm:flex-row sm:items-center sm:justify-between sm:gap-3"><a routerLink="/calendar" class="min-w-0 truncate text-navy hover:text-gold-dark"><span class="font-medium">{{ e.eventType.toLowerCase() }}</span> {{ e.title }}</a>
                    <time class="shrink-0 text-xs text-navy/70" [attr.datetime]="e.startsAt">{{ e.startsAt | date: 'EEE d MMM, HH:mm' }}</time></li>
                } @empty { <li class="py-6 text-center text-navy/70">Nothing scheduled.</li> }
              </ul></section>
          }
        </div>
      }
    </section>
  `,
})
export class DashboardPage {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected readonly today = new Date();
  protected readonly data = signal<Dashboard | null>(null);
  protected readonly finance = signal<FinanceSummary | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly firstName = computed(() => (this.auth.user()?.fullName ?? '').split(' ')[0]);
  protected readonly actions = computed(() => ACTIONS.filter((a) => this.auth.hasAny(a.any)));
  protected readonly workloadItems = computed<Count[]>(() =>
    (this.data()?.workload ?? []).map((w) => ({ key: w.userId, label: w.name, value: w.leadMatters + w.supportingMatters })));

  constructor() {
    if (!this.auth.hasAny(['DASHBOARD_VIEW'])) {
      this.router.navigateByUrl('/portal');
      return;
    }
    this.api.get<Dashboard>('/dashboard').subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e) => { this.error.set(errorMessage(e)); this.loading.set(false); },
    });
    // Finance figures are optional: only people who may see them ask for them, and a failure leaves the rest intact.
    if (this.auth.hasAny(['REPORT_FINANCE', 'BILLING_WRITE'])) {
      this.api.get<FinanceSummary>('/billing/summary').subscribe({ next: (f) => this.finance.set(f), error: () => this.finance.set(null) });
    }
  }

  protected money(amount: number): string { return RWF.format(amount); }
}

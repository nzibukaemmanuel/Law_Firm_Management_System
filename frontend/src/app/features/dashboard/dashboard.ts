import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { Count, Dashboard } from '../../core/legal-models';
import { BarChart } from './bar-chart';

@Component({
  selector: 'lx-dashboard',
  imports: [BarChart, DatePipe, RouterLink],
  template: `
    <section class="mx-auto max-w-6xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">Welcome, {{ firstName() }}</h1>
      <p class="mt-1 text-navy/60">
        @if (data()?.firmWide) { Firm-wide overview. } @else { Your matters and the clients you can see. }
      </p>

      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      @if (loading()) {
        <div class="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          @for (i of [1, 2, 3, 4]; track i) { <div class="lx-card h-24 animate-pulse"></div> }
        </div>
      } @else if (data(); as d) {
        <div class="mt-6 grid gap-4 sm:grid-cols-2 lg:grid-cols-4">
          @if (d.matters; as m) {
            <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/60">Open matters</p>
              <p class="mt-2 font-serif text-4xl font-semibold text-navy">{{ m.open }}</p>
              <p class="text-xs text-navy/60">of {{ m.total }} total</p></div>
            <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/60">Opened, last 30 days</p>
              <p class="mt-2 font-serif text-4xl font-semibold text-navy">{{ m.openedLast30Days }}</p></div>
          }
          @if (d.clients; as c) {
            <div class="lx-card"><p class="text-xs font-semibold uppercase tracking-wide text-navy/60">Active clients</p>
              <p class="mt-2 font-serif text-4xl font-semibold text-navy">{{ c.active }}</p>
              <p class="text-xs text-navy/60">{{ c.newThisMonth }} new this month</p></div>
          }
          @if (d.conflictsAwaitingReview !== undefined && d.conflictsAwaitingReview !== null) {
            <a routerLink="/conflicts" class="lx-card block transition hover:ring-gold">
              <p class="text-xs font-semibold uppercase tracking-wide text-navy/60">Conflict checks to review</p>
              <p class="mt-2 font-serif text-4xl font-semibold text-navy">{{ d.conflictsAwaitingReview }}</p></a>
          }
        </div>

        <div class="mt-4 grid gap-4 lg:grid-cols-2">
          @if (d.matters; as m) {
            <div class="lx-card"><h2 class="text-sm font-semibold text-navy">Matters by status</h2>
              <lx-bar-chart class="mt-3 block" label="Matters by status" [items]="m.byStatus" /></div>
            <div class="lx-card"><h2 class="text-sm font-semibold text-navy">Matters by category</h2>
              <lx-bar-chart class="mt-3 block" label="Matters by category" [items]="m.byCategory" /></div>
          }
          @if (d.clients; as c) {
            <div class="lx-card"><h2 class="text-sm font-semibold text-navy">Clients by status</h2>
              <lx-bar-chart class="mt-3 block" label="Clients by status" [items]="c.byStatus" /></div>
          }
          @if (d.workload; as w) {
            <div class="lx-card"><h2 class="text-sm font-semibold text-navy">Lawyer workload (open matters)</h2>
              <lx-bar-chart class="mt-3 block" label="Open matters per lawyer" [items]="workloadItems()" />
              <p class="mt-2 text-xs text-navy/60">Counts matters where the lawyer is lead or supporting.</p></div>
          }
        </div>

        <div class="lx-card mt-4">
          <h2 class="text-sm font-semibold text-navy">Recent matter activity</h2>
          <ul class="mt-3 divide-y divide-navy/5">
            @for (a of d.recentActivity; track a.at + a.matterId) {
              <li class="flex items-center justify-between gap-3 py-2 text-sm">
                <a [routerLink]="['/matters', a.matterId]" class="text-navy hover:text-gold-dark"><span class="font-medium">{{ a.reference }}</span> {{ a.title }}</a>
                <time class="shrink-0 text-xs text-navy/60" [attr.datetime]="a.at">{{ a.at | date: 'medium' }}</time>
              </li>
            } @empty { <li class="py-6 text-center text-sm text-navy/60">No matter activity yet.</li> }
          </ul>
        </div>

        <div class="mt-4 grid gap-4 lg:grid-cols-2">
          @if (d.myTasks; as t) {
            <a routerLink="/tasks" class="lx-card block transition hover:ring-gold">
              <h2 class="text-sm font-semibold text-navy">My tasks</h2>
              <dl class="mt-3 grid grid-cols-3 gap-2 text-center">
                <div><dd class="font-serif text-3xl font-semibold text-navy">{{ t.open }}</dd><dt class="text-xs text-navy/60">Open</dt></div>
                <div><dd class="font-serif text-3xl font-semibold" [class.text-danger]="t.overdue > 0">{{ t.overdue }}</dd><dt class="text-xs text-navy/60">Overdue</dt></div>
                <div><dd class="font-serif text-3xl font-semibold text-navy">{{ t.dueThisWeek }}</dd><dt class="text-xs text-navy/60">Due this week</dt></div>
              </dl></a>
          }
          @if (d.upcoming; as u) {
            <div class="lx-card"><h2 class="text-sm font-semibold text-navy">Next 7 days</h2>
              <ul class="mt-3 divide-y divide-navy/5 text-sm">
                @for (e of u; track e.id) {
                  <li class="flex items-center justify-between gap-3 py-2"><a routerLink="/calendar" class="truncate text-navy hover:text-gold-dark"><span class="font-medium">{{ e.eventType.toLowerCase() }}</span> {{ e.title }}</a>
                    <time class="shrink-0 text-xs text-navy/60" [attr.datetime]="e.startsAt">{{ e.startsAt | date: 'EEE d MMM, HH:mm' }}</time></li>
                } @empty { <li class="py-6 text-center text-navy/60">Nothing scheduled.</li> }
              </ul></div>
          }
        </div>
      }
    </section>
  `,
})
export class DashboardPage {
  private readonly api = inject(ApiService);
  protected readonly data = signal<Dashboard | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly firstName = computed(() => (inject(AuthService).user()?.fullName ?? '').split(' ')[0]);
  protected readonly workloadItems = computed<Count[]>(() =>
    (this.data()?.workload ?? []).map((w) => ({ key: w.userId, label: w.name, value: w.leadMatters + w.supportingMatters })));

  private readonly router = inject(Router);

  constructor() {
    if (!inject(AuthService).hasAny(['DASHBOARD_VIEW'])) {
      this.router.navigateByUrl('/portal');
      return;
    }
    this.api.get<Dashboard>('/dashboard').subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); },
      error: (e) => { this.error.set(errorMessage(e)); this.loading.set(false); },
    });
  }
}

import { Component, computed, inject } from '@angular/core';
import { AuthService } from '../../core/auth/auth.service';

@Component({
  selector: 'lx-overview',
  template: `
    <section class="mx-auto max-w-4xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">Welcome, {{ firstName() }}</h1>
      <p class="mt-1 text-navy/60">Your workspace and access at a glance.</p>

      <div class="mt-8 grid gap-4 sm:grid-cols-2">
        <div class="lx-card">
          <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/60">Your roles</h2>
          <p class="mt-3 flex flex-wrap gap-2">
            @for (r of user()?.roles; track r) { <span class="lx-badge-neutral">{{ pretty(r) }}</span> }
          </p>
        </div>
        <div class="lx-card">
          <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/60">Account security</h2>
          <p class="mt-3 text-sm">
            Multi-factor authentication:
            @if (user()?.mfaEnabled) { <span class="lx-badge-ok">Enabled</span> } @else { <span class="lx-badge-bad">Not enabled</span> }
          </p>
        </div>
      </div>

      <div class="lx-card mt-4">
        <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/60">What you can do</h2>
        <div class="mt-4 space-y-4">
          @for (g of grouped(); track g.module) {
            <div>
              <p class="text-xs font-semibold text-gold-dark">{{ pretty(g.module) }}</p>
              <p class="mt-1 flex flex-wrap gap-1.5">
                @for (p of g.codes; track p) { <span class="lx-badge-neutral font-mono text-[11px]">{{ p }}</span> }
              </p>
            </div>
          } @empty { <p class="text-sm text-navy/60">No permissions are assigned to your roles yet. Contact an administrator.</p> }
        </div>
      </div>
    </section>
  `,
})
export class Overview {
  protected readonly user = inject(AuthService).user;
  protected readonly firstName = computed(() => (this.user()?.fullName ?? '').split(' ')[0]);
  protected readonly grouped = computed(() => {
    const by = new Map<string, string[]>();
    for (const p of this.user()?.permissions ?? []) {
      const module = p.split('_')[0];
      by.set(module, [...(by.get(module) ?? []), p]);
    }
    return [...by].map(([module, codes]) => ({ module, codes }));
  });
  protected pretty(s: string): string {
    return s.replace(/_/g, ' ').toLowerCase().replace(/^\w/, (c) => c.toUpperCase());
  }
}

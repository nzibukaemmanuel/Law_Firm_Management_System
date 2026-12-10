import { Component, inject } from '@angular/core';
import { toSignal } from '@angular/core/rxjs-interop';
import { catchError, map, of, startWith } from 'rxjs';
import { SystemService } from '../../core/system.service';

@Component({
  selector: 'lx-home',
  template: `
    <main class="mx-auto flex min-h-screen max-w-3xl flex-col justify-center px-6 py-16">
      <p class="text-sm font-semibold tracking-[0.3em] text-gold-dark">LEXORA</p>
      <h1 class="mt-3 font-serif text-4xl font-semibold text-navy sm:text-5xl">Manage with clarity.<br />Practice with confidence.</h1>
      <p class="mt-4 max-w-xl text-slate-brand">Law Firm Management System for Rwanda. Foundation build - sign-in arrives in Phase 2.</p>

      <section class="lx-card mt-10" aria-live="polite">
        <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/60">Platform status</h2>
        @switch (status().state) {
          @case ('loading') { <p class="mt-3 text-sm">Connecting to the Lexora API...</p> }
          @case ('up') {
            <p class="mt-3 flex items-center gap-2"><span class="lx-badge-ok">Connected</span>
              <span class="text-sm">{{ status().name }} - API {{ status().version }}</span></p>
          }
          @default { <p class="mt-3"><span class="lx-badge-bad">Unreachable</span>
              <span class="ml-2 text-sm">Start the backend on port 8081.</span></p> }
        }
      </section>
    </main>
  `,
})
export class Home {
  private readonly system = inject(SystemService);
  protected readonly status = toSignal(
    this.system.info().pipe(
      map((i) => ({ state: 'up' as const, name: i.name, version: i.apiVersion })),
      catchError(() => of({ state: 'down' as const, name: '', version: '' })),
      startWith({ state: 'loading' as const, name: '', version: '' }),
    ),
    { requireSync: true },
  );
}
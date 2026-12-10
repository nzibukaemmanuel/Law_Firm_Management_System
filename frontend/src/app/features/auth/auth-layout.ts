import { Component } from '@angular/core';

/** Shared split-screen frame for the unauthenticated screens. */
@Component({
  selector: 'lx-auth-layout',
  template: `
    <div class="grid min-h-screen lg:grid-cols-[1.1fr_1fr]">
      <aside class="hidden flex-col justify-between bg-navy p-12 text-white lg:flex">
        <p class="text-sm font-semibold tracking-[0.3em] text-gold">LEXORA</p>
        <div>
          <h1 class="font-serif text-4xl font-semibold leading-tight">Manage with clarity.<br />Practice with confidence.</h1>
          <p class="mt-4 max-w-md text-white/70">A secure workspace for matters, clients, documents and billing - built for the way your firm works.</p>
        </div>
        <p class="text-xs text-white/50">Confidential. Access is monitored and audited.</p>
      </aside>
      <main class="flex items-center justify-center px-6 py-12">
        <div class="w-full max-w-md">
          <p class="mb-8 text-sm font-semibold tracking-[0.3em] text-gold-dark lg:hidden">LEXORA</p>
          <ng-content />
        </div>
      </main>
    </div>
  `,
})
export class AuthLayout {}
import { Component } from '@angular/core';

/** Shared split-screen frame for the unauthenticated screens. */
@Component({
  selector: 'lx-auth-layout',
  template: `
    <div class="grid min-h-screen lg:grid-cols-[1.1fr_1fr]">
      <aside class="hidden flex-col justify-between bg-white p-12 text-navy lg:flex">
        <img src="brand/lexora-logo.png" alt="LEXORA Law Firm Management System" class="w-full max-w-md" />
        <div>
          <h1 class="font-serif text-4xl font-semibold leading-tight">Manage with clarity.<br />Practice with confidence.</h1>
          <p class="mt-4 max-w-md text-navy/70">A secure workspace for matters, clients, documents and billing - built for the way your firm works.</p>
        </div>
        <p class="text-xs text-navy/70">Confidential. Access is monitored and audited.</p>
      </aside>
      <main class="flex items-center justify-center bg-navy px-6 py-12">
        <div class="w-full max-w-md rounded-2xl bg-soft p-8 shadow-xl">
          <img src="brand/lexora-logo.png" alt="LEXORA Law Firm Management System" class="mb-8 w-64 lg:hidden" />
          <ng-content />
        </div>
      </main>
    </div>
  `,
})
export class AuthLayout {}
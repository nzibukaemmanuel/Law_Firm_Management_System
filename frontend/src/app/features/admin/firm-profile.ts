import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { I18n, TPipe } from '../../core/i18n/i18n';

interface Firm { name: string; address: string; phone: string; email: string; vatNumber: string }

/** The firm's name, address, contact details and VAT / TIN number, printed at the top of invoices and statements. */
@Component({
  selector: 'lx-firm-profile',
  imports: [ReactiveFormsModule, TPipe],
  template: `
    <section class="mx-auto max-w-2xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">{{ 'Firm profile' | t }}</h1>
      <p class="text-navy/70">{{ 'These details are printed at the top of every invoice and account statement.' | t }}</p>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (saved()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm" role="status">{{ 'Saved.' | t }}</p> }
      <form class="lx-card mt-4 grid gap-3" [formGroup]="form" (ngSubmit)="save()" novalidate>
        <div><label class="lx-label" for="fp-name">{{ 'Firm name' | t }}</label><input id="fp-name" class="lx-input" formControlName="name" maxlength="150" /></div>
        <div><label class="lx-label" for="fp-addr">{{ 'Address' | t }}</label><textarea id="fp-addr" class="lx-input" rows="3" formControlName="address" maxlength="400"></textarea></div>
        <div class="grid gap-3 sm:grid-cols-2">
          <div><label class="lx-label" for="fp-phone">{{ 'Phone' | t }}</label><input id="fp-phone" class="lx-input" formControlName="phone" maxlength="40" autocomplete="off" /></div>
          <div><label class="lx-label" for="fp-email">{{ 'Email' | t }}</label><input id="fp-email" type="email" class="lx-input" formControlName="email" maxlength="150" autocomplete="off" /></div>
        </div>
        <div><label class="lx-label" for="fp-vat">{{ 'VAT / TIN number' | t }}</label><input id="fp-vat" class="lx-input" formControlName="vatNumber" maxlength="40" autocomplete="off" /></div>
        <div><button class="lx-btn-primary" type="submit" [disabled]="busy()">{{ 'Save' | t }}</button></div>
      </form>
    </section>
  `,
})
export class FirmProfile {
  private readonly api = inject(ApiService);
  private readonly i18n = inject(I18n);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly form = this.fb.group({ name: ['', Validators.required], address: [''], phone: [''], email: [''], vatNumber: [''] });
  protected readonly error = signal<string | null>(null);
  protected readonly saved = signal(false);
  protected readonly busy = signal(false);

  constructor() {
    this.api.get<Firm>('/admin/firm-profile').subscribe({ next: (f) => this.form.patchValue(f), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected save(): void {
    this.saved.set(false);
    if (this.form.invalid) { this.error.set(this.i18n.t('Enter the firm\'s name.')); return; }
    this.error.set(null);
    this.busy.set(true);
    this.api.put<Firm>('/admin/firm-profile', this.form.getRawValue()).subscribe({
      next: (f) => { this.busy.set(false); this.form.patchValue(f); this.saved.set(true); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

import { PasswordToggle } from '../../core/ui/password-toggle';
import { Component, inject, input, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { AuthLayout } from './auth-layout';
import { PASSWORD_HINT, passwordPolicy } from './password-rules';

const matches = (g: AbstractControl): ValidationErrors | null =>
  g.get('newPassword')?.value === g.get('confirm')?.value ? null : { mismatch: true };

@Component({
  selector: 'lx-reset-password',
  imports: [ReactiveFormsModule, RouterLink, AuthLayout, PasswordToggle],
  template: `
    <lx-auth-layout>
      <h2 class="font-serif text-3xl font-semibold text-navy">Choose a new password</h2>
      @if (!token()) {
        <p class="mt-6 rounded-lg bg-danger/10 p-4 text-sm text-danger" role="alert">This link is missing its token. Request a new one.</p>
        <p class="mt-4 text-sm"><a class="text-slate-brand underline" routerLink="/forgot-password">Request a reset link</a></p>
      } @else {
        <form class="mt-6 space-y-4" [formGroup]="form" (ngSubmit)="submit()" novalidate>
          <div>
            <label class="lx-label" for="np">New password</label>
            <input id="np" class="lx-input" type="password" lxPasswordToggle formControlName="newPassword" autocomplete="new-password" />
            <p class="mt-1 text-xs" [class.text-danger]="form.controls.newPassword.touched && form.controls.newPassword.invalid">{{ hint }}</p>
          </div>
          <div>
            <label class="lx-label" for="cp">Confirm password</label>
            <input id="cp" class="lx-input" type="password" lxPasswordToggle formControlName="confirm" autocomplete="new-password" />
            @if (form.touched && form.hasError('mismatch')) { <p class="mt-1 text-xs text-danger">Passwords do not match.</p> }
          </div>
          @if (error()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
          <button class="lx-btn-primary w-full" type="submit" [disabled]="busy()">Save password</button>
        </form>
      }
    </lx-auth-layout>
  `,
})
export class ResetPassword {
  readonly token = input<string>();
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);
  private readonly auth = inject(AuthService);
  protected readonly hint = PASSWORD_HINT;
  protected readonly form = inject(FormBuilder).nonNullable.group(
    { newPassword: ['', [Validators.required, passwordPolicy]], confirm: [''] },
    { validators: matches },
  );
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  constructor() {
    // A set-password link belongs to whoever opens it. If this browser is still signed in as someone else (for
    // example the administrator who sent the invitation), end that session first, so the new person never
    // inherits it and lands in the staff area.
    if (this.auth.isAuthenticated()) this.auth.logout().subscribe();
  }

  protected submit(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    this.busy.set(true);
    this.api.post('/auth/reset-password', { token: this.token(), newPassword: this.form.getRawValue().newPassword }).subscribe({
      next: () => this.auth.logout().subscribe(() => this.router.navigate(['/login'], { queryParams: { reset: 1 } })),
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}
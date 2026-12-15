import { PasswordToggle } from '../../core/ui/password-toggle';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ActivatedRoute, Router, RouterLink } from '@angular/router';
import { errorCode, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { AuthLayout } from './auth-layout';

@Component({
  selector: 'lx-login',
  imports: [ReactiveFormsModule, RouterLink, AuthLayout, PasswordToggle],
  template: `
    <lx-auth-layout>
      <h2 class="font-serif text-3xl font-semibold text-navy">Sign in</h2>
      <p class="mt-1 text-sm text-navy/70">Use your Lexora account.</p>

      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }

      <form class="mt-6 space-y-4" [formGroup]="form" (ngSubmit)="submit()" novalidate>
        <div>
          <label class="lx-label" for="email">Email</label>
          <input id="email" class="lx-input" type="email" formControlName="email" autocomplete="username" />
          @if (form.controls.email.touched && form.controls.email.invalid) {
            <p class="mt-1 text-xs text-danger">Enter a valid email address.</p>
          }
        </div>
        <div>
          <label class="lx-label" for="password">Password</label>
          <input id="password" class="lx-input" type="password" lxPasswordToggle formControlName="password" autocomplete="current-password" />
          @if (form.controls.password.touched && form.controls.password.invalid) {
            <p class="mt-1 text-xs text-danger">Enter your password.</p>
          }
        </div>
        @if (mfaRequired()) {
          <div>
            <label class="lx-label" for="mfa">Authentication code</label>
            <input id="mfa" class="lx-input tracking-widest" inputmode="text" maxlength="16" autocomplete="one-time-code"
                   formControlName="mfaCode" placeholder="6-digit code or recovery code" />
          </div>
        }
        @if (error()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
        <button class="lx-btn-primary w-full" type="submit" [disabled]="busy()">{{ busy() ? 'Signing in...' : 'Sign in' }}</button>
      </form>
      <p class="mt-4 text-center text-sm"><a class="text-slate-brand underline" routerLink="/forgot-password">Forgot your password?</a></p>
    </lx-auth-layout>
  `,
})
export class Login {
  private readonly fb = inject(FormBuilder).nonNullable;
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly route = inject(ActivatedRoute);

  protected readonly form = this.fb.group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', Validators.required],
    mfaCode: [''],
  });
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly mfaRequired = signal(false);
  protected readonly notice = signal(this.route.snapshot.queryParamMap.get('reset') ? 'Password updated. You can now sign in.' : null);

  protected submit(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    this.busy.set(true);
    this.error.set(null);
    const { email, password, mfaCode } = this.form.getRawValue();
    this.auth.login(email.trim(), password, mfaCode).subscribe({
      next: () => this.router.navigateByUrl(this.auth.hasAny(['PORTAL_ACCESS']) && !this.auth.hasAny(['DASHBOARD_VIEW']) ? '/portal' : this.safeReturnUrl()),
      error: (e) => {
        this.busy.set(false);
        if (errorCode(e) === 'MFA_REQUIRED') { this.mfaRequired.set(true); return; }
        this.error.set(errorMessage(e, 'Sign-in failed. Please try again.'));
      },
    });
  }

  /** Only same-app relative paths are honoured (prevents open redirects). */
  private safeReturnUrl(): string {
    const url = this.route.snapshot.queryParamMap.get('returnUrl');
    return url && url.startsWith('/') && !url.startsWith('//') ? url : '/';
  }
}
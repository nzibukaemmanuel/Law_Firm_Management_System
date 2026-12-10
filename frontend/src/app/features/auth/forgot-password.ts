import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthLayout } from './auth-layout';

@Component({
  selector: 'lx-forgot-password',
  imports: [ReactiveFormsModule, RouterLink, AuthLayout],
  template: `
    <lx-auth-layout>
      <h2 class="font-serif text-3xl font-semibold text-navy">Reset your password</h2>
      <p class="mt-1 text-sm text-navy/60">Enter your email and we will send a reset link if an account exists.</p>
      @if (sent()) {
        <p class="mt-6 rounded-lg bg-success/10 p-4 text-sm text-success" role="status">
          If an account exists for that email, a reset link is on its way. The link expires in 60 minutes.
        </p>
      } @else {
        <form class="mt-6 space-y-4" [formGroup]="form" (ngSubmit)="submit()" novalidate>
          <div>
            <label class="lx-label" for="fp-email">Email</label>
            <input id="fp-email" class="lx-input" type="email" formControlName="email" autocomplete="username" />
          </div>
          @if (error()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
          <button class="lx-btn-primary w-full" type="submit" [disabled]="busy()">Send reset link</button>
        </form>
      }
      <p class="mt-4 text-center text-sm"><a class="text-slate-brand underline" routerLink="/login">Back to sign in</a></p>
    </lx-auth-layout>
  `,
})
export class ForgotPassword {
  private readonly api = inject(ApiService);
  protected readonly form = inject(FormBuilder).nonNullable.group({ email: ['', [Validators.required, Validators.email]] });
  protected readonly busy = signal(false);
  protected readonly sent = signal(false);
  protected readonly error = signal<string | null>(null);

  protected submit(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    this.busy.set(true);
    this.api.post('/auth/forgot-password', { email: this.form.getRawValue().email.trim() }).subscribe({
      next: () => this.sent.set(true),
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}
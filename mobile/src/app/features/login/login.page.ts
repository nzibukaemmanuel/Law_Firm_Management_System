import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { IonButton, IonContent, IonInput, IonInputPasswordToggle, IonItem, IonList, IonSpinner } from '@ionic/angular';
import { errorCode, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth.service';
import { UserSummary } from '../../core/models';

const STAFF_PERMISSIONS = ['CALENDAR_READ', 'TASK_READ', 'MATTER_READ', 'MATTER_READ_ALL'];

/** Why this person cannot use the app, or null when they can. Pure so it can be tested on its own. */
export function whyNotAllowed(user: UserSummary): string | null {
  if (user.mfaSetupRequired) {
    return 'Your role requires multi-factor authentication. Set it up in the Lexora web app first, then sign in here.';
  }
  if (!user.permissions.some((p) => STAFF_PERMISSIONS.includes(p))) {
    return 'This app is for firm staff. Clients can use the client portal on the web.';
  }
  return null;
}

@Component({
  selector: 'app-login',
  imports: [ReactiveFormsModule, IonContent, IonList, IonItem, IonInput, IonInputPasswordToggle, IonButton, IonSpinner],
  template: `
    <ion-content class="ion-padding">
      <div style="max-width: 24rem; margin: 12vh auto 0;">
        <h1 style="font-family: Georgia, serif; font-size: 2rem; margin: 0;">Lexora</h1>
        <p style="margin: 0.25rem 0 1.5rem; opacity: 0.7;">Manage with clarity. Practice with confidence.</p>
        <form [formGroup]="form" (ngSubmit)="submit()" novalidate>
          <ion-list lines="full">
            <ion-item><ion-input label="Email" labelPlacement="floating" type="email" inputmode="email" autocomplete="username" formControlName="email" /></ion-item>
            <ion-item><ion-input label="Password" labelPlacement="floating" type="password" autocomplete="current-password" formControlName="password"><ion-input-password-toggle slot="end" /></ion-input></ion-item>
            @if (needsCode()) {
              <ion-item><ion-input label="Authentication code or recovery code" labelPlacement="floating" autocomplete="one-time-code" maxlength="16" formControlName="mfaCode" /></ion-item>
            }
          </ion-list>
          @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
          <ion-button type="submit" expand="block" style="margin-top: 1rem;" [disabled]="busy()">
            @if (busy()) { <ion-spinner name="dots" /> } @else { Sign in }
          </ion-button>
        </form>
      </div>
    </ion-content>
  `,
})
export class LoginPage {
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly needsCode = signal(false);
  protected readonly form = this.fb.group({
    email: ['', [Validators.required, Validators.email]],
    password: ['', Validators.required],
    mfaCode: [''],
  });

  submit(): void {
    if (this.form.invalid) { this.error.set('Enter your email and password.'); return; }
    const { email, password, mfaCode } = this.form.getRawValue();
    this.busy.set(true);
    this.error.set(null);
    this.auth.login(email.trim(), password, mfaCode.trim()).subscribe({
      next: (user) => {
        const blocked = whyNotAllowed(user);
        if (blocked) {
          this.auth.signOut().subscribe(() => { this.busy.set(false); this.error.set(blocked); });
          return;
        }
        this.busy.set(false);
        this.form.patchValue({ password: '', mfaCode: '' });
        this.router.navigate(['/tabs']);
      },
      error: (e) => {
        this.busy.set(false);
        if (errorCode(e) === 'MFA_REQUIRED') { this.needsCode.set(true); this.error.set('Enter the code from your authenticator app.'); return; }
        this.error.set(errorMessage(e));
      },
    });
  }
}

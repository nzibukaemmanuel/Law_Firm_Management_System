import { PasswordToggle } from '../../core/ui/password-toggle';
import { CalendarFeed } from './calendar-feed';
import { SignIns } from './signins';
import { StaffDigest } from './staff-digest';
import { Component, inject, signal } from '@angular/core';
import { AbstractControl, FormBuilder, ReactiveFormsModule, ValidationErrors, Validators } from '@angular/forms';
import { Router } from '@angular/router';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { MfaEnabled, MfaSetup } from '../../core/models';
import { PASSWORD_HINT, passwordPolicy } from '../auth/password-rules';

const differs = (g: AbstractControl): ValidationErrors | null =>
  g.get('currentPassword')?.value !== g.get('newPassword')?.value ? null : { same: true };

@Component({
  selector: 'lx-account',
  imports: [ReactiveFormsModule, PasswordToggle, StaffDigest, SignIns, CalendarFeed],
  template: `
    <section class="mx-auto max-w-3xl space-y-6">
      <h1 class="font-serif text-3xl font-semibold text-navy">Account & security</h1>

      <div class="lx-card">
        <h2 class="text-lg font-semibold">Change password</h2>
        <form class="mt-4 grid gap-4 sm:max-w-md" [formGroup]="pwForm" (ngSubmit)="changePassword()" novalidate>
          <div><label class="lx-label" for="cur">Current password</label>
            <input id="cur" class="lx-input" type="password" lxPasswordToggle formControlName="currentPassword" autocomplete="current-password" /></div>
          <div><label class="lx-label" for="new">New password</label>
            <input id="new" class="lx-input" type="password" lxPasswordToggle formControlName="newPassword" autocomplete="new-password" />
            <p class="mt-1 text-xs" [class.text-danger]="pwForm.controls.newPassword.touched && pwForm.controls.newPassword.invalid">{{ hint }}</p>
            @if (pwForm.touched && pwForm.hasError('same')) { <p class="mt-1 text-xs text-danger">Choose a password different from the current one.</p> }
          </div>
          @if (pwError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ pwError() }}</p> }
          <div><button class="lx-btn-primary" type="submit" [disabled]="busy()">Update password</button></div>
        </form>
        <p class="mt-3 text-xs text-navy/70">You will be signed out everywhere after changing your password.</p>
      </div>

      <div class="lx-card">
        <h2 class="text-lg font-semibold">Multi-factor authentication</h2>
        @if (user()?.mfaSetupRequired) {
          <p class="mt-3 rounded-lg bg-warning/10 p-3 text-sm" role="alert">Your role requires multi-factor authentication. Set it up now to continue using Lexora.</p>
        }
        @if (recoveryCodes().length) {
          <div class="mt-3 rounded-lg border border-navy/15 p-3 text-sm">
            <p class="font-medium">Save these recovery codes now</p>
            <p class="mt-1 text-navy/70">Each works once if you lose your authenticator. They are shown only this time.</p>
            <ul class="mt-2 grid grid-cols-2 gap-1 font-mono tracking-wider">@for (c of recoveryCodes(); track c) { <li>{{ c }}</li> }</ul>
            <button class="lx-btn-ghost mt-3" type="button" (click)="recoveryCodes.set([])">I have saved them</button>
          </div>
        }
        @if (user()?.mfaEnabled && !recoveryCodes().length) {
          <p class="mt-3 text-sm"><span class="lx-badge-ok">Enabled</span> Your account requires an authenticator code at sign-in.</p>
        } @else if (!setup()) {
          <p class="mt-3 text-sm text-navy/70">Add a second step to protect confidential client information. Works with any authenticator app.</p>
          <button class="lx-btn-accent mt-4" type="button" (click)="startMfa()" [disabled]="busy()">Set up authenticator</button>
        } @else {
          <ol class="mt-3 list-decimal space-y-3 pl-5 text-sm">
            <li>Scan this code with your authenticator app:
              @if (qr()) {
                <img class="mt-2 h-44 w-44 rounded-lg border border-navy/10 bg-white p-2" [src]="qr()!" alt="QR code for the authenticator app" />
              }
              <span class="mt-2 block">Or add a time-based account manually using this key:</span>
              <p class="mt-1 break-all rounded-lg bg-soft p-3 font-mono text-sm tracking-wider">{{ setup()!.secret }}</p>
              <details class="mt-1 text-xs text-navy/70"><summary class="cursor-pointer">Or use the otpauth link</summary>
                <p class="mt-1 break-all font-mono">{{ setup()!.otpauthUri }}</p></details>
            </li>
            <li>Enter the 6-digit code it shows to confirm:
              <form class="mt-2 flex gap-2" [formGroup]="mfaForm" (ngSubmit)="enableMfa()">
                <input class="lx-input max-w-[10rem] tracking-widest" inputmode="numeric" maxlength="6" formControlName="code" aria-label="Authenticator code" />
                <button class="lx-btn-primary" type="submit" [disabled]="busy()">Enable</button>
              </form>
            </li>
          </ol>
        }
        @if (mfaError()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ mfaError() }}</p> }
      </div>

      <lx-staff-digest />

      <lx-calendar-feed />

      <div class="lx-card">
        <h2 class="text-lg font-semibold">Sessions</h2>
        <p class="mt-2 text-sm text-navy/70">These are the places you are signed in. Sign out of any you do not recognise, or of every device at once.</p>
        <lx-signins />
        <button class="lx-btn-ghost mt-4" type="button" (click)="signOutEverywhere()">Sign out everywhere</button>
      </div>
    </section>
  `,
})
export class Account {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly user = this.auth.user;
  protected readonly hint = PASSWORD_HINT;
  protected readonly busy = signal(false);
  protected readonly pwError = signal<string | null>(null);
  protected readonly mfaError = signal<string | null>(null);
  protected readonly setup = signal<MfaSetup | null>(null);
  protected readonly recoveryCodes = signal<string[]>([]);
  protected readonly qr = signal<string | null>(null);

  protected readonly pwForm = this.fb.group(
    { currentPassword: ['', Validators.required], newPassword: ['', [Validators.required, passwordPolicy]] },
    { validators: differs },
  );
  protected readonly mfaForm = this.fb.group({ code: ['', [Validators.required, Validators.pattern(/^\d{6}$/)]] });

  protected changePassword(): void {
    if (this.pwForm.invalid) { this.pwForm.markAllAsTouched(); return; }
    this.busy.set(true);
    this.pwError.set(null);
    this.api.post('/auth/change-password', this.pwForm.getRawValue()).subscribe({
      next: () => { this.auth.clear(); this.router.navigate(['/login'], { queryParams: { reset: 1 } }); },
      error: (e) => { this.busy.set(false); this.pwError.set(errorMessage(e)); },
    });
  }

  protected startMfa(): void {
    this.busy.set(true);
    this.api.post<MfaSetup>('/auth/mfa/setup').subscribe({
      next: (s) => { this.setup.set(s); this.busy.set(false); void this.drawQr(s.otpauthUri); },
      error: (e) => { this.busy.set(false); this.mfaError.set(errorMessage(e)); },
    });
  }

  /** Drawn in the browser so the secret never goes to a third-party QR service. */
  private async drawQr(uri: string): Promise<void> {
    try {
      const { toString } = await import('qrcode');
      const svg = await toString(uri, { type: 'svg', margin: 0 });
      this.qr.set('data:image/svg+xml;charset=utf-8,' + encodeURIComponent(svg));
    } catch {
      this.qr.set(null); // the manual key is still shown
    }
  }

  protected enableMfa(): void {
    if (this.mfaForm.invalid) { this.mfaForm.markAllAsTouched(); return; }
    this.busy.set(true);
    this.mfaError.set(null);
    this.api.post<MfaEnabled>('/auth/mfa/enable', this.mfaForm.getRawValue()).subscribe({
      next: (r) => this.auth.reloadProfile().subscribe(() => { this.recoveryCodes.set(r.recoveryCodes); this.setup.set(null); this.qr.set(null); this.busy.set(false); }),
      error: (e) => { this.busy.set(false); this.mfaError.set(errorMessage(e)); },
    });
  }

  protected signOutEverywhere(): void {
    this.api.post('/auth/logout-all').subscribe(() => { this.auth.clear(); this.router.navigate(['/login']); });
  }
}

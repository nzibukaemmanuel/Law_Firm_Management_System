import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';

/** Staff edit the contact card clients see on the portal Help page. */
@Component({
  selector: 'lx-contact-card',
  imports: [ReactiveFormsModule],
  template: `
    <form class="lx-card max-w-xl space-y-3" [formGroup]="form" (ngSubmit)="save()" novalidate>
      <p class="text-sm text-navy/70">Clients see this on the Help page of their portal, next to the name and email of the lawyer on each of their matters.</p>
      @if (error()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (saved()) { <p class="rounded-lg bg-success/10 p-3 text-sm" role="status">Saved.</p> }
      <div><label class="lx-label" for="cc-p">Phone</label><input id="cc-p" class="lx-input" formControlName="phone" maxlength="40" /></div>
      <div><label class="lx-label" for="cc-e">Email</label><input id="cc-e" type="email" class="lx-input" formControlName="email" maxlength="254" /></div>
      <div><label class="lx-label" for="cc-a">Address</label><input id="cc-a" class="lx-input" formControlName="address" maxlength="300" /></div>
      <div><label class="lx-label" for="cc-h">Opening hours</label><input id="cc-h" class="lx-input" formControlName="hours" maxlength="200" /></div>
      <div><label class="lx-label" for="cc-u">Note for urgent matters</label><input id="cc-u" class="lx-input" formControlName="urgentNote" maxlength="300" /></div>
      <button class="lx-btn-primary" type="submit" [disabled]="busy()">Save</button>
    </form>
  `,
})
export class ContactCard {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly form = this.fb.group({ phone: [''], email: [''], address: [''], hours: [''], urgentNote: [''] });
  protected readonly error = signal<string | null>(null);
  protected readonly saved = signal(false);
  protected readonly busy = signal(false);

  constructor() {
    this.api.get<Record<string, string | null>>('/portal-requests/contact-card').subscribe({
      next: (c) => this.form.reset({ phone: c['phone'] ?? '', email: c['email'] ?? '', address: c['address'] ?? '', hours: c['hours'] ?? '', urgentNote: c['urgentNote'] ?? '' }),
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected save(): void {
    this.busy.set(true);
    this.error.set(null);
    this.saved.set(false);
    this.api.put('/portal-requests/contact-card', this.form.getRawValue()).subscribe({
      next: () => { this.busy.set(false); this.saved.set(true); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

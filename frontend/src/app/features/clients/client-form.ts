import { Component, inject, input, output, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorCode, errorMessage } from '../../core/api.service';
import { ClientDetail, DuplicateCandidate, QuickConflictMatch } from '../../core/legal-models';
import { Modal } from '../../core/ui/modal';
import { HttpErrorResponse } from '@angular/common/http';
import { LxSelect } from '../../core/ui/lx-select';

/** Create or edit a client. A suspected duplicate is shown with the matching records and must be confirmed explicitly. */
@Component({
  selector: 'lx-client-form',
  imports: [LxSelect, ReactiveFormsModule, Modal],
  template: `
    <lx-modal [heading]="client() ? 'Edit client' : 'New client'" (closed)="closed.emit()">
      <form [formGroup]="form" (ngSubmit)="submit(false)" class="space-y-3" novalidate>
        <div>
          <label class="lx-label" for="cf-type">Client type</label>
          <select id="cf-type" class="lx-input" formControlName="type">
            <option value="INDIVIDUAL">Individual</option><option value="CORPORATE">Corporate</option>
          </select>
        </div>
        @if (form.controls.type.value === 'INDIVIDUAL') {
          <div class="grid gap-3 sm:grid-cols-2">
            <div><label class="lx-label" for="cf-first">First name</label><input id="cf-first" class="lx-input" formControlName="firstName" /></div>
            <div><label class="lx-label" for="cf-last">Last name</label><input id="cf-last" class="lx-input" formControlName="lastName" (blur)="lookUp()" /></div>
          </div>
          <div><label class="lx-label" for="cf-nid">National ID (optional)</label><input id="cf-nid" class="lx-input" formControlName="nationalId" /></div>
        } @else {
          <div><label class="lx-label" for="cf-co">Company name</label><input id="cf-co" class="lx-input" formControlName="companyName" (blur)="lookUp()" /></div>
          <div><label class="lx-label" for="cf-reg">Registration number (optional)</label><input id="cf-reg" class="lx-input" formControlName="registrationNumber" /></div>
        }
        <div class="grid gap-3 sm:grid-cols-2">
          <div><label class="lx-label" for="cf-email">Email</label><input id="cf-email" class="lx-input" type="email" formControlName="email" /></div>
          <div><label class="lx-label" for="cf-phone">Phone</label><input id="cf-phone" class="lx-input" formControlName="phone" /></div>
        </div>
        <div class="grid gap-3 sm:grid-cols-2">
          <div><label class="lx-label" for="cf-city">City</label><input id="cf-city" class="lx-input" formControlName="city" /></div>
          <div><label class="lx-label" for="cf-country">Country</label><input id="cf-country" class="lx-input" formControlName="country" /></div>
        </div>
        <div>
          <label class="lx-label" for="cf-status">Status</label>
          <select id="cf-status" class="lx-input" formControlName="status">
            <option value="PROSPECT">Prospect</option><option value="ACTIVE">Active</option><option value="INACTIVE">Inactive</option>
          </select>
        </div>

        @if (possibleConflicts().length) {
          <div class="rounded-lg bg-warning/10 p-3 text-sm" role="status" data-testid="conflict-notice">
            <p class="font-medium">This name resembles records the firm already holds. Run a conflict check before opening a matter.</p>
            <ul class="mt-1 list-disc pl-5">
              @for (m of possibleConflicts(); track $index) { <li>{{ m.matchedName }} - {{ kind(m.entityType) }} ({{ m.matterReference || m.clientReference }})</li> }
            </ul>
          </div>
        }
        @if (duplicates().length) {
          <div class="rounded-lg border border-gold bg-gold/10 p-3 text-sm" role="alert">
            <p class="font-semibold text-navy">This looks like an existing client:</p>
            <ul class="mt-1 list-disc pl-5">
              @for (d of duplicates(); track d.id) { <li><span class="font-medium">{{ d.displayName }}</span> ({{ d.reference }}) - {{ d.reasons.join(', ') }}</li> }
            </ul>
            <p class="mt-2 text-xs text-navy/70">Check the existing record before creating another one.</p>
          </div>
        }
        @if (error()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
        <div class="flex justify-end gap-2 pt-2">
          <button class="lx-btn-ghost" type="button" (click)="closed.emit()">Cancel</button>
          @if (duplicates().length) {
            <button class="lx-btn-accent" type="button" [disabled]="busy()" (click)="submit(true)">Save anyway</button>
          } @else {
            <button class="lx-btn-primary" type="submit" [disabled]="busy()">Save client</button>
          }
        </div>
      </form>
    </lx-modal>
  `,
})
export class ClientForm {
  readonly client = input<ClientDetail | null>(null);
  readonly saved = output<ClientDetail>();
  readonly closed = output<void>();

  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly duplicates = signal<DuplicateCandidate[]>([]);
  protected readonly possibleConflicts = signal<QuickConflictMatch[]>([]);

  protected kind(t: string): string {
    return t === 'CLIENT' ? 'existing client' : t === 'CLIENT_CONTACT' ? 'client contact' : 'party on a matter';
  }

  /** Looks the typed name up among clients, contacts and matter parties. Advice only; a missing permission or an error shows nothing. */
  protected lookUp(): void {
    if (this.client()) return;
    const v = this.form.getRawValue();
    const name = (v.type === 'INDIVIDUAL' ? v.firstName + ' ' + v.lastName : v.companyName).trim();
    if (name.length < 3) { this.possibleConflicts.set([]); return; }
    this.api.get<QuickConflictMatch[]>('/conflicts/checks/quick?name=' + encodeURIComponent(name)).subscribe({
      next: (m) => this.possibleConflicts.set(m), error: () => this.possibleConflicts.set([]),
    });
  }

  protected readonly form = this.fb.group({
    type: ['INDIVIDUAL' as 'INDIVIDUAL' | 'CORPORATE', Validators.required],
    firstName: [''], lastName: [''], nationalId: [''], companyName: [''], registrationNumber: [''],
    email: ['', Validators.email], phone: [''], city: [''], country: ['Rwanda'], status: ['ACTIVE'],
  });

  ngOnInit(): void {
    const c = this.client();
    if (c) {
      this.form.patchValue({ ...c, type: c.type, firstName: c.firstName ?? '', lastName: c.lastName ?? '', nationalId: c.nationalId ?? '',
        companyName: c.companyName ?? '', registrationNumber: c.registrationNumber ?? '', email: c.email ?? '', phone: c.phone ?? '',
        city: c.city ?? '', country: c.country ?? '' });
      this.form.controls.type.disable();
    }
  }

  protected submit(confirmDuplicate: boolean): void {
    const v = this.form.getRawValue();
    const individual = v.type === 'INDIVIDUAL';
    if (individual ? !v.firstName.trim() || !v.lastName.trim() : !v.companyName.trim()) {
      this.error.set(individual ? 'First and last name are required.' : 'Company name is required.');
      return;
    }
    if (this.form.controls.email.invalid) { this.error.set('Enter a valid email address.'); return; }
    const body = Object.fromEntries(Object.entries(v).map(([k, val]) => [k, typeof val === 'string' && val.trim() === '' ? null : val]));
    this.busy.set(true);
    this.error.set(null);
    const c = this.client();
    const req = c
      ? this.api.put<ClientDetail>(`/clients/${c.id}?confirmDuplicate=${confirmDuplicate}`, body)
      : this.api.post<ClientDetail>(`/clients?confirmDuplicate=${confirmDuplicate}`, body);
    req.subscribe({
      next: (d) => { this.busy.set(false); this.saved.emit(d); },
      error: (e) => {
        this.busy.set(false);
        if (errorCode(e) === 'DUPLICATE_SUSPECTED' && e instanceof HttpErrorResponse) {
          this.duplicates.set(((e.error as { error?: { details?: DuplicateCandidate[] } }).error?.details) ?? []);
          this.error.set(null);
        } else { this.error.set(errorMessage(e)); }
      },
    });
  }
}

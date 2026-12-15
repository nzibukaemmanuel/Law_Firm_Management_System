import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { Category, ClientSummary, ConflictSummary, Department, LawyerOption, MatterDetail, pretty } from '../../core/legal-models';
import { PageResponse } from '../../core/models';
import { LxSelect } from '../../core/ui/lx-select';

@Component({
  selector: 'lx-matter-form',
  imports: [LxSelect, ReactiveFormsModule, RouterLink],
  template: `
    <section class="mx-auto max-w-3xl">
      <a routerLink="/matters" class="text-sm text-navy/60 hover:text-navy">&larr; All matters</a>
      <h1 class="mt-3 font-serif text-3xl font-semibold text-navy">New matter</h1>
      <form [formGroup]="form" (ngSubmit)="save()" class="lx-card mt-6 space-y-4" novalidate>
        <div><label class="lx-label" for="mf-title">Title</label><input id="mf-title" class="lx-input" formControlName="title" /></div>

        <div>
          <label class="lx-label" for="mf-client-q">Client</label>
          <input id="mf-client-q" class="lx-input" type="search" placeholder="Type to search clients" (input)="searchClients($event)" autocomplete="off" />
          <select class="lx-input mt-2" formControlName="clientId" aria-label="Select client" size="4">
            @for (c of clients(); track c.id) { <option [value]="c.id">{{ c.displayName }} ({{ c.reference }})</option> }
          </select>
        </div>

        <div class="grid gap-3 sm:grid-cols-2">
          <div><label class="lx-label" for="mf-cat">Category</label>
            <select id="mf-cat" class="lx-input" formControlName="categoryId"><option value="">Select...</option>@for (c of categories(); track c.id) { <option [value]="c.id">{{ c.name }}</option> }</select></div>
          <div><label class="lx-label" for="mf-pri">Priority</label>
            <select id="mf-pri" class="lx-input" formControlName="priority"><option value="LOW">Low</option><option value="MEDIUM">Medium</option><option value="HIGH">High</option><option value="URGENT">Urgent</option></select></div>
          <div><label class="lx-label" for="mf-dept">Department (optional)</label>
            <select id="mf-dept" class="lx-input" formControlName="departmentId"><option value="">Select a check</option>@for (d of departments(); track d.id) { <option [value]="d.id">{{ d.name }}</option> }</select></div>
          <div><label class="lx-label" for="mf-case">Case number (optional)</label><input id="mf-case" class="lx-input" formControlName="caseNumber" /></div>
          <div><label class="lx-label" for="mf-court">Court / tribunal (optional)</label><input id="mf-court" class="lx-input" formControlName="court" /></div>
          <div><label class="lx-label" for="mf-jur">Jurisdiction (optional)</label><input id="mf-jur" class="lx-input" formControlName="jurisdiction" /></div>
        </div>
        <div><label class="lx-label" for="mf-desc">Description (optional)</label><textarea id="mf-desc" class="lx-input" rows="3" formControlName="description"></textarea></div>

        @if (canAssign()) {
          <fieldset class="rounded-lg border border-navy/10 p-3">
            <legend class="px-1 text-sm font-medium text-navy">Lawyers</legend>
            <label class="lx-label" for="mf-lead">Lead lawyer</label>
            <select id="mf-lead" class="lx-input" formControlName="leadUserId"><option value="">Me</option>@for (l of leads(); track l.id) { <option [value]="l.id">{{ l.fullName }}</option> }</select>
            <p class="lx-label mt-3">Supporting lawyers</p>
            <div class="max-h-32 space-y-1 overflow-y-auto">
              @for (l of lawyers(); track l.id) { <label class="flex items-center gap-2 text-sm"><input type="checkbox" [checked]="supporting().has(l.id)" (change)="toggle(l.id)" />{{ l.fullName }}</label> }
            </div>
          </fieldset>
        } @else { <p class="text-sm text-navy/60">You will be the lead lawyer. A partner can add other lawyers afterwards.</p> }

        <div>
          <label class="lx-label" for="mf-cc">Conflict check (required)</label>
          <select id="mf-cc" class="lx-input" formControlName="conflictCheckId"><option value="">None</option>
            @for (c of cleared(); track c.id) { <option [value]="c.id">{{ c.reference }} - {{ c.purpose || pretty(c.decision || c.status) }}</option> }</select>
          <p class="mt-1 text-xs text-navy/60">Only checks with no matches, or cleared by a reviewer, can be linked.</p>
          @if (canOverride() && !form.controls.conflictCheckId.value) {
            <label class="lx-label mt-3" for="mf-ov">Open without a check - reason</label>
            <textarea id="mf-ov" class="lx-input" rows="2" formControlName="conflictOverrideReason"></textarea>
            <p class="mt-1 text-xs text-navy/60">Recorded on the matter and in the audit log.</p>
          }
        </div>

        @if (error()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
        <div class="flex justify-end gap-2"><a class="lx-btn-ghost" routerLink="/matters">Cancel</a>
          <button class="lx-btn-primary" type="submit" [disabled]="busy()">Open matter</button></div>
      </form>
    </section>
  `,
})
export class MatterForm {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly clients = signal<ClientSummary[]>([]);
  protected readonly categories = signal<Category[]>([]);
  protected readonly departments = signal<Department[]>([]);
  protected readonly lawyers = signal<LawyerOption[]>([]);
  protected readonly cleared = signal<ConflictSummary[]>([]);
  protected readonly supporting = signal<Set<string>>(new Set());
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly canAssign = computed(() => this.auth.hasAny(['MATTER_ASSIGN']));
  protected readonly canOverride = computed(() => this.auth.hasAny(['CONFLICT_REVIEW']));
  protected readonly leads = computed(() => this.lawyers().filter((l) => l.canLead));

  protected readonly form = this.fb.group({
    title: ['', [Validators.required, Validators.maxLength(250)]], clientId: ['', Validators.required], categoryId: ['', Validators.required],
    priority: ['MEDIUM'], departmentId: [''], caseNumber: [''], court: [''], jurisdiction: [''], description: [''], leadUserId: [''], conflictCheckId: [''], conflictOverrideReason: [''],
  });

  constructor() {
    this.searchClients();
    this.api.get<Category[]>('/matter-categories').subscribe({ next: (c) => this.categories.set(c), error: () => undefined });
    this.api.get<Department[]>('/departments').subscribe({ next: (d) => this.departments.set(d), error: () => this.departments.set([]) });
    if (this.canAssign()) this.api.get<LawyerOption[]>('/matters/assignable-lawyers').subscribe({ next: (l) => this.lawyers.set(l), error: () => undefined });
    if (this.auth.hasAny(['CONFLICT_CHECK', 'CONFLICT_REVIEW'])) {
      this.api.get<ConflictSummary[]>('/conflicts/checks').subscribe({
        next: (l) => this.cleared.set(l.filter((c) => c.status === 'NO_MATCHES' || c.decision === 'NO_CONFLICT')), error: () => undefined,
      });
    }
  }

  protected searchClients(e?: Event): void {
    const q = e ? (e.target as HTMLInputElement).value.trim() : '';
    this.api.get<PageResponse<ClientSummary>>(`/clients?size=10&q=${encodeURIComponent(q)}`).subscribe({
      next: (d) => this.clients.set(d.items), error: () => this.clients.set([]),
    });
  }

  protected toggle(id: string): void {
    const s = new Set(this.supporting());
    if (s.has(id)) s.delete(id); else s.add(id);
    this.supporting.set(s);
  }

  protected save(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); this.error.set('Title, client and category are required.'); return; }
    const v = this.form.getRawValue();
    if (!v.conflictCheckId && !v.conflictOverrideReason.trim()) {
      this.error.set(this.canOverride() ? 'Select a conflict check, or give a reason for opening without one.' : 'Run a conflict check first, then select it here.');
      return;
    }
    const body = {
      ...Object.fromEntries(Object.entries(v).map(([k, val]) => [k, val === '' ? null : val])),
      supportingUserIds: this.canAssign() ? [...this.supporting()] : [],
    };
    this.busy.set(true);
    this.api.post<MatterDetail>('/matters', body).subscribe({
      next: (m) => this.router.navigate(['/matters', m.id]),
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

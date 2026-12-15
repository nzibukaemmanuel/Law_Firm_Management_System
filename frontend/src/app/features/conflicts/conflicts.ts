import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { FormArray, FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { ConflictDetail, ConflictSummary, pretty } from '../../core/legal-models';
import { ClientPaging } from '../../core/ui/client-paging';
import { TableSearch } from '../../core/ui/table-search';
import { Modal } from '../../core/ui/modal';
import { Pager } from '../../core/ui/pager';
import { RowMenu } from '../../core/ui/row-menu';
import { LxSelect } from '../../core/ui/lx-select';

const ROLES = ['PROSPECTIVE_CLIENT', 'OPPOSING_PARTY', 'RELATED_ORGANIZATION', 'OTHER'];

@Component({
  selector: 'lx-conflicts',
  imports: [TableSearch, LxSelect, Pager, RowMenu, ReactiveFormsModule, DatePipe, Modal],
  template: `
    <section class="mx-auto max-w-7xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Conflict checks</h1>
          <p class="text-navy/70">Search existing clients and matter parties before taking on new work. The system only flags possible matches; a reviewer decides.</p></div>
        @if (canCheck()) { <button class="lx-btn-primary" type="button" (click)="open()">New check</button> }
      </div>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <lx-table-search [paging]="paging" />
      <div class="lx-card mt-6 overflow-x-auto p-0">
        <table class="lx-table">
          <thead class="border-b border-navy/10 bg-soft text-xs uppercase tracking-wide text-navy/70">
            <tr><th class="px-4 py-3">Reference</th><th class="px-4 py-3">Purpose</th><th class="px-4 py-3">Requested by</th><th class="px-4 py-3">Matches</th><th class="px-4 py-3">Status</th><th class="px-4 py-3">Date</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr>
          </thead>
          <tbody>
            @for (c of paging.rows(); track c.id) {
              <tr class="cursor-pointer border-b border-navy/5 last:border-0 hover:bg-soft/60" tabindex="0" (click)="view(c.id)" (keydown.enter)="view(c.id)">
                <td class="px-4 py-3 font-medium">{{ c.reference }}</td><td class="lx-wrap px-4 py-3">{{ c.purpose || '-' }}</td>
                <td class="px-4 py-3">{{ c.requestedBy }}</td><td class="px-4 py-3">{{ c.matchCount }}</td>
                <td class="px-4 py-3"><span [class]="statusClass(c)">{{ c.decision ? pretty(c.decision) : pretty(c.status) }}</span></td>
                <td class="px-4 py-3 text-navy/70">{{ c.createdAt | date: 'mediumDate' }}</td>
                <td class="lx-actions"><lx-row-menu [actions]="[{ id: 'view', label: 'View details', icon: 'eye' }]" [label]="'Actions for ' + c.reference" (selected)="view(c.id)" /></td>
              </tr>
            } @empty { <tr><td colspan="7" class="px-4 py-10 text-center text-navy/70">No conflict checks yet.</td></tr> }
          </tbody>
        </table>
        <lx-pager [page]="paging.page()" [size]="paging.size()" [total]="paging.total()" (pageChange)="paging.goto($event)" (sizeChange)="paging.setSize($event)" />
      </div>
    </section>

    @if (creating()) {
      <lx-modal heading="New conflict check" (closed)="creating.set(false)">
        <form [formGroup]="form" (ngSubmit)="run()" class="space-y-3" novalidate>
          <div><label class="lx-label" for="cc-purpose">Purpose (optional)</label><input id="cc-purpose" class="lx-input" formControlName="purpose" placeholder="e.g. New instruction from Acme Ltd" /></div>
          <div formArrayName="subjects" class="space-y-3">
            @for (s of subjects.controls; track $index; let i = $index) {
              <div [formGroupName]="i" class="rounded-lg border border-navy/10 p-3">
                <div class="grid gap-2 sm:grid-cols-2">
                  <div><label class="lx-label" [for]="'cs-n' + i">Name</label><input [id]="'cs-n' + i" class="lx-input" formControlName="name" /></div>
                  <div><label class="lx-label" [for]="'cs-r' + i">Role</label>
                    <select [id]="'cs-r' + i" class="lx-input" formControlName="role">@for (r of roles; track r) { <option [value]="r">{{ pretty(r) }}</option> }</select></div>
                </div>
                <div class="mt-2"><label class="lx-label" [for]="'cs-i' + i">ID / registration number (optional)</label><input [id]="'cs-i' + i" class="lx-input" formControlName="identifier" /></div>
                @if (subjects.length > 1) { <button class="mt-2 text-xs text-danger underline" type="button" (click)="subjects.removeAt(i)">Remove</button> }
              </div>
            }
          </div>
          @if (subjects.length < 10) { <button class="lx-btn-ghost" type="button" (click)="addSubject()">Add another name</button> }
          @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="creating.set(false)">Cancel</button>
            <button class="lx-btn-primary" type="submit" [disabled]="busy()">Run check</button></div>
        </form>
      </lx-modal>
    }

    @if (detail(); as d) {
      <lx-modal [heading]="d.reference" (closed)="detail.set(null)">
        <p class="text-sm"><span [class]="d.status === 'NO_MATCHES' ? 'lx-badge-ok' : 'lx-badge-neutral'">{{ pretty(d.decision || d.status) }}</span>
          <span class="ml-2 text-navy/70">Requested by {{ d.requestedBy }}</span></p>
        <h3 class="mt-4 text-xs font-semibold uppercase tracking-wide text-navy/70">Names searched</h3>
        <ul class="mt-1 text-sm">@for (s of d.subjects; track s.id) { <li>{{ s.name }} <span class="text-navy/70">({{ pretty(s.role) }})</span></li> }</ul>
        <h3 class="mt-4 text-xs font-semibold uppercase tracking-wide text-navy/70">Possible matches</h3>
        <ul class="mt-1 divide-y divide-navy/5 text-sm">
          @for (m of d.matches; track m.id) {
            <li class="py-2"><span class="font-medium">{{ m.matchedName }}</span> <span class="text-navy/70">for "{{ m.subjectName }}"</span>
              <span class="block text-xs text-navy/70">{{ pretty(m.entityType) }}, {{ m.matchedField === 'IDENTIFIER' ? 'same identifier' : 'similar name' }}
                ({{ (m.score * 100).toFixed(0) }}%) {{ m.clientReference }} {{ m.matterReference }}</span></li>
          } @empty { <li class="py-2 text-navy/70">No matches were found.</li> }
        </ul>
        @if (d.reviewedBy) {
          <p class="mt-4 rounded-lg bg-soft p-3 text-sm">Reviewed by {{ d.reviewedBy }} - <strong>{{ pretty(d.decision) }}</strong>{{ d.reviewNotes ? ': ' + d.reviewNotes : '' }}</p>
        } @else if (canReview()) {
          <form [formGroup]="reviewForm" (ngSubmit)="review(d.id)" class="mt-4 space-y-3" novalidate>
            <div><label class="lx-label" for="rv-d">Decision</label>
              <select id="rv-d" class="lx-input" formControlName="decision"><option value="NO_CONFLICT">No conflict</option><option value="CONFLICT_EXISTS">Conflict exists</option><option value="NEEDS_ESCALATION">Needs escalation</option></select></div>
            <div><label class="lx-label" for="rv-n">Notes (required unless there is no conflict)</label><textarea id="rv-n" class="lx-input" rows="3" formControlName="notes"></textarea></div>
            @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
            <div class="flex justify-end"><button class="lx-btn-primary" type="submit" [disabled]="busy()">Record decision</button></div>
          </form>
        } @else { <p class="mt-4 text-sm text-navy/70">Waiting for a reviewer's decision.</p> }
      </lx-modal>
    }
  `,
})
export class ConflictsPage {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly roles = ROLES;
  protected readonly list = signal<ConflictSummary[]>([]);
  protected readonly detail = signal<ConflictDetail | null>(null);
  protected readonly creating = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly canCheck = computed(() => this.auth.hasAny(['CONFLICT_CHECK']));
  protected readonly canReview = computed(() => this.auth.hasAny(['CONFLICT_REVIEW']));

  protected readonly form = this.fb.group({ purpose: [''], subjects: this.fb.array([this.subject()]) });
  protected readonly reviewForm = this.fb.group({ decision: ['NO_CONFLICT'], notes: [''] });
  protected get subjects(): FormArray { return this.form.controls.subjects as FormArray; }

  constructor() { this.load(); }

  private subject() {
    return this.fb.group({ name: ['', [Validators.required, Validators.maxLength(200)]], role: ['PROSPECTIVE_CLIENT'], identifier: [''] });
  }
  protected addSubject(): void { this.subjects.push(this.subject()); }
  protected statusClass(c: ConflictSummary): string {
    return c.decision === 'NO_CONFLICT' || c.status === 'NO_MATCHES' ? 'lx-badge-ok' : c.decision ? 'lx-badge-bad' : 'lx-badge-neutral';
  }

  protected open(): void {
    this.form.reset({ purpose: '' });
    this.subjects.clear();
    this.addSubject();
    this.formError.set(null);
    this.creating.set(true);
  }

  private load(): void {
    this.api.get<ConflictSummary[]>('/conflicts/checks').subscribe({ next: (l) => this.list.set(l), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected run(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); this.formError.set('Every name must be filled in.'); return; }
    const v = this.form.getRawValue();
    this.busy.set(true);
    this.api.post<ConflictDetail>('/conflicts/checks', {
      purpose: v.purpose || null,
      subjects: (v.subjects as { name: string; role: string; identifier: string }[]).map((s) => ({ ...s, identifier: s.identifier || null })),
    }).subscribe({
      next: (d) => { this.busy.set(false); this.creating.set(false); this.detail.set(d); this.load(); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }

  protected readonly paging = new ClientPaging(() => this.list());

  protected view(id: string): void {
    this.formError.set(null);
    this.reviewForm.reset({ decision: 'NO_CONFLICT', notes: '' });
    this.api.get<ConflictDetail>(`/conflicts/checks/${id}`).subscribe({ next: (d) => this.detail.set(d), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected review(id: string): void {
    this.busy.set(true);
    const v = this.reviewForm.getRawValue();
    this.api.post<ConflictDetail>(`/conflicts/checks/${id}/review`, { decision: v.decision, notes: v.notes || null }).subscribe({
      next: (d) => { this.busy.set(false); this.detail.set(d); this.formError.set(null); this.load(); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }
}

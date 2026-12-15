import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { DataRequestItem, pretty } from '../../core/legal-models';
import { ClientPaging } from '../../core/ui/client-paging';
import { TableSearch } from '../../core/ui/table-search';
import { Modal } from '../../core/ui/modal';
import { Pager } from '../../core/ui/pager';
import { RowMenu } from '../../core/ui/row-menu';

/** Queue of data-subject requests for privacy managers, with a due date and a recorded decision. */
@Component({
  selector: 'lx-data-requests',
  imports: [TableSearch, Pager, RowMenu, DatePipe, RouterLink, ReactiveFormsModule, Modal],
  template: `
    <section class="mx-auto max-w-7xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">Data-subject requests</h1>
      <p class="text-navy/70">Access, correction, erasure, objection and portability requests. Carrying out the decision (for example deleting data) is a separate, supervised step.</p>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      <lx-table-search [paging]="paging" />
      <div class="lx-card mt-5 overflow-x-auto p-0"><table class="lx-table">
        <thead class="border-b border-navy/10 bg-soft text-xs uppercase tracking-wide text-navy/70"><tr><th class="px-4 py-3">Client</th><th class="px-4 py-3">Type</th><th class="px-4 py-3">Due</th><th class="px-4 py-3">Status</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr></thead>
        <tbody>@for (r of paging.rows(); track r.id) {
          <tr class="cursor-pointer border-b border-navy/5 last:border-0 hover:bg-soft/60" tabindex="0" (click)="select(r)" (keydown.enter)="select(r)">
            <td class="px-4 py-3 font-medium">{{ r.clientName }}</td><td class="px-4 py-3">{{ pretty(r.requestType) }}</td>
            <td class="px-4 py-3"><span [class]="r.overdue ? 'font-medium text-danger' : ''">{{ r.dueDate | date: 'mediumDate' }}{{ r.overdue ? ' (overdue)' : '' }}</span></td>
            <td class="px-4 py-3">{{ pretty(r.status) }}</td>
            <td class="lx-actions"><lx-row-menu [actions]="[{ id: 'review', label: 'Review request', icon: 'eye' }]" [label]="'Actions for ' + r.clientName" (selected)="select(r)" /></td></tr>
        } @empty { <tr><td colspan="5" class="px-4 py-10 text-center text-navy/70">No requests.</td></tr> }</tbody></table>
        <lx-pager [page]="paging.page()" [size]="paging.size()" [total]="paging.total()" (pageChange)="paging.goto($event)" (sizeChange)="paging.setSize($event)" /></div>
    </section>
    @if (selected(); as r) {
      <lx-modal [heading]="pretty(r.requestType) + ' request'" (closed)="selected.set(null)">
        <p class="text-sm"><a [routerLink]="['/clients', r.clientId]" class="underline" (click)="selected.set(null)">{{ r.clientName }}</a> - due {{ r.dueDate | date: 'mediumDate' }}</p>
        <p class="mt-3 whitespace-pre-line text-sm">{{ r.details }}</p>
        @if (r.status !== 'OPEN') { <p class="mt-4 rounded-lg bg-soft p-3 text-sm"><strong>{{ pretty(r.status) }}</strong>: {{ r.decisionNotes }}</p> }
        @else {
          <form [formGroup]="form" class="mt-4 space-y-3" novalidate>
            <div><label class="lx-label" for="dr-n">Decision notes</label><textarea id="dr-n" rows="3" class="lx-input" formControlName="notes"></textarea></div>
            @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
            <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="decide(r, false)">Reject</button><button class="lx-btn-primary" type="button" (click)="decide(r, true)">Mark fulfilled</button></div>
          </form>
        }
      </lx-modal>
    }
  `,
})
export class DataRequestsPage {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly items = signal<DataRequestItem[]>([]);
  protected readonly selected = signal<DataRequestItem | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly form = this.fb.group({ notes: ['', Validators.required] });

  constructor() { this.load(); }
  private load(): void { this.api.get<DataRequestItem[]>('/privacy/data-requests').subscribe({ next: (l) => this.items.set(l), error: (e) => this.error.set(errorMessage(e)) }); }
  protected readonly paging = new ClientPaging(() => this.items());

  protected select(r: DataRequestItem): void { this.form.reset(); this.formError.set(null); this.selected.set(r); }

  protected decide(r: DataRequestItem, fulfilled: boolean): void {
    if (this.form.invalid) { this.formError.set('Record the reason for the decision.'); return; }
    this.api.post<DataRequestItem>(`/privacy/data-requests/${r.id}/decision`, { fulfilled, notes: this.form.getRawValue().notes }).subscribe({
      next: (d) => { this.selected.set(d); this.load(); }, error: (e) => this.formError.set(errorMessage(e)),
    });
  }
}

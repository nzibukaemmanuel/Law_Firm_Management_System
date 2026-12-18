import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { debounceTime, merge } from 'rxjs';
import { downloadFile } from '../../core/ui/list-export';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { PageResponse } from '../../core/models';
import { ClientSummary, pretty, STATUS_BADGE } from '../../core/legal-models';
import { Modal } from '../../core/ui/modal';
import { Pager } from '../../core/ui/pager';
import { RowAction, RowMenu } from '../../core/ui/row-menu';
import { ClientForm } from './client-form';
import { LxSelect } from '../../core/ui/lx-select';
import { ClientDeleteDialog, DeleteOutcome } from './client-delete-dialog';

@Component({
  selector: 'lx-clients-list',
  imports: [LxSelect, Pager, RowMenu, Modal, ReactiveFormsModule, RouterLink, ClientForm, ClientDeleteDialog],
  template: `
    <section class="mx-auto max-w-7xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Clients</h1>
          <p class="text-navy/70">Individuals and organisations the firm acts for.</p></div>
        <div class="flex gap-2">
          <button class="lx-btn-ghost" type="button" (click)="exportFile('csv')" [disabled]="exporting()">Download as spreadsheet</button>
          <button class="lx-btn-ghost" type="button" (click)="exportFile('pdf')" [disabled]="exporting()">Download as PDF</button>
          @if (canImport()) { <a class="lx-btn-ghost" routerLink="/clients/import">Import from Excel</a> }
          @if (canWrite()) { <button class="lx-btn-primary" type="button" (click)="creating.set(true)">New client</button> }
        </div>
      </div>

      <div class="mt-6 flex flex-wrap gap-3">
        <input class="lx-input max-w-xs" type="search" [formControl]="q" placeholder="Search name, ID, email, phone" aria-label="Search clients" />
        <select class="lx-input max-w-[10rem]" [formControl]="type" aria-label="Filter by type">
          <option value="">All types</option><option value="INDIVIDUAL">Individual</option><option value="CORPORATE">Corporate</option>
        </select>
        <select class="lx-input max-w-[10rem]" [formControl]="status" aria-label="Filter by status">
          <option value="">Not archived</option><option value="PROSPECT">Prospect</option><option value="ACTIVE">Active</option>
          <option value="INACTIVE">Inactive</option><option value="ARCHIVED">Archived</option>
        </select>
      </div>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }

      <div class="lx-card mt-4 overflow-x-auto p-0">
        <table class="lx-table">
          <thead class="border-b border-navy/10 bg-soft text-xs uppercase tracking-wide text-navy/70">
            <tr><th class="px-4 py-3">Client</th><th class="px-4 py-3">Type</th><th class="px-4 py-3">Status</th><th class="px-4 py-3">Contact</th><th class="px-4 py-3">City</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr>
          </thead>
          <tbody>
            @if (loading()) {
              @for (i of [1,2,3,4]; track i) { <tr><td colspan="6" class="px-4 py-4"><div class="h-4 animate-pulse rounded bg-navy/10"></div></td></tr> }
            } @else {
              @for (c of data()?.items; track c.id) {
                <tr class="border-b border-navy/5 last:border-0 hover:bg-soft/60">
                  <td class="px-4 py-3"><a [routerLink]="['/clients', c.id]" class="font-medium text-navy hover:text-gold-dark">{{ c.displayName }}</a>
                    <p class="text-xs text-navy/70">{{ c.reference }}</p></td>
                  <td class="px-4 py-3">{{ pretty(c.type) }}</td>
                  <td class="px-4 py-3"><span [class]="badge(c.status)">{{ pretty(c.status) }}</span></td>
                  <td class="px-4 py-3 text-navy/70">{{ c.email || c.phone || '-' }}</td>
                  <td class="px-4 py-3 text-navy/70">{{ c.city || '-' }}</td>
                  <td class="lx-actions"><lx-row-menu [actions]="actionsFor(c)" [label]="'Actions for ' + c.displayName" (selected)="onAction(c, $event)" /></td>
                </tr>
              } @empty { <tr><td colspan="6" class="px-4 py-10 text-center text-navy/70">No clients match your search.</td></tr> }
            }
          </tbody>
        </table>
        @if (data(); as d) { <lx-pager [page]="d.page" [size]="size()" [total]="d.totalElements" (pageChange)="goto($event)" (sizeChange)="setSize($event)" /> }
      </div>
    </section>

    @if (toArchive(); as c) {
      <lx-modal heading="Archive this client?" (closed)="toArchive.set(null)">
        <p class="text-sm">{{ c.displayName }} will be hidden from the default list. Archiving is refused while the client has open matters.</p>
        <div class="mt-5 flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="toArchive.set(null)">Cancel</button>
          <button class="lx-btn-primary" type="button" (click)="archive(c)">Archive</button></div>
      </lx-modal>
    }

    @if (toDelete(); as c) {
      <lx-client-delete-dialog [client]="c" (closed)="toDelete.set(null)" (done)="deleted($event)" />
    }

    @if (creating()) {
      <lx-client-form (closed)="creating.set(false)" (saved)="onSaved($event.id)" />
    }
  `,
})
export class ClientsList {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected readonly pretty = pretty;
  protected readonly canWrite = computed(() => this.auth.hasAny(['CLIENT_WRITE']));
  protected readonly canImport = computed(() => this.auth.hasAny(['CLIENT_IMPORT']));
  protected readonly q = new FormControl('', { nonNullable: true });
  protected readonly type = new FormControl('', { nonNullable: true });
  protected readonly status = new FormControl('', { nonNullable: true });
  protected readonly data = signal<PageResponse<ClientSummary> | null>(null);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly exporting = signal(false);
  protected readonly creating = signal(false);
  private page = 0;

  constructor() {
    merge(this.q.valueChanges.pipe(debounceTime(300)), this.type.valueChanges, this.status.valueChanges)
      .pipe(takeUntilDestroyed()).subscribe(() => { this.page = 0; this.load(); });
    this.load();
  }

  protected readonly toArchive = signal<ClientSummary | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly toDelete = signal<ClientSummary | null>(null);
  protected readonly canArchive = computed(() => this.auth.hasAny(['CLIENT_ARCHIVE']));
  protected readonly canDelete = computed(() => this.auth.hasAny(['CLIENT_DELETE']));

  protected actionsFor(c: ClientSummary): RowAction[] {
    const list: RowAction[] = [{ id: 'view', label: 'View details', icon: 'eye', link: ['/clients', c.id] }];
    if (this.canArchive()) list.push(c.status === 'ARCHIVED' ? { id: 'restore', label: 'Restore client', icon: 'refresh' } : { id: 'archive', label: 'Archive client', icon: 'archive', danger: true });
    if (this.canDelete() && c.status === 'ARCHIVED') list.push({ id: 'delete', label: 'Delete permanently', icon: 'trash', danger: true });
    return list;
  }

  protected onAction(c: ClientSummary, id: string): void {
    if (id === 'archive') this.toArchive.set(c);
    if (id === 'restore') this.post(`/clients/${c.id}/restore`);
    if (id === 'delete') this.toDelete.set(c);
  }

  protected deleted(o: DeleteOutcome): void {
    this.toDelete.set(null);
    this.notice.set(o === 'DELETED' ? 'Client deleted.' : 'Deletion sent for approval.');
    this.load();
  }

  protected archive(c: ClientSummary): void { this.toArchive.set(null); this.post(`/clients/${c.id}/archive`); }

  private post(path: string): void {
    this.api.post<unknown>(path).subscribe({ next: () => this.load(), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected badge(s: string): string { return STATUS_BADGE[s] ?? 'lx-badge-neutral'; }
  protected readonly size = signal(10);
  protected goto(p: number): void { this.page = p; this.load(); }
  protected setSize(n: number): void { this.size.set(n); this.page = 0; this.load(); }
  protected onSaved(id: string): void { this.creating.set(false); this.router.navigate(['/clients', id]); }

  /** The clients the filters match (up to 5000), as a spreadsheet. */
  protected exportFile(ext: 'csv' | 'pdf'): void {
    this.exporting.set(true);
    downloadFile(this.api, `/exports/clients.${ext}`, { q: this.q.value, type: this.type.value, status: this.status.value }, `clients.${ext}`,
      (e) => { this.exporting.set(false); this.error.set(e); });
  }

  private load(): void {
    this.loading.set(true);
    const params = new URLSearchParams({ page: String(this.page), size: String(this.size()), q: this.q.value.trim(), type: this.type.value, status: this.status.value });
    this.api.get<PageResponse<ClientSummary>>(`/clients?${params}`).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); this.error.set(null); },
      error: (e) => { this.loading.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

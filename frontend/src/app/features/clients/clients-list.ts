import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { Router, RouterLink } from '@angular/router';
import { debounceTime, merge } from 'rxjs';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { PageResponse } from '../../core/models';
import { ClientSummary, pretty, STATUS_BADGE } from '../../core/legal-models';
import { ClientForm } from './client-form';

@Component({
  selector: 'lx-clients-list',
  imports: [ReactiveFormsModule, RouterLink, ClientForm],
  template: `
    <section class="mx-auto max-w-6xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Clients</h1>
          <p class="text-navy/60">Individuals and organisations the firm acts for.</p></div>
        <div class="flex gap-2">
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

      <div class="lx-card mt-4 overflow-x-auto p-0">
        <table class="w-full text-left text-sm">
          <thead class="border-b border-navy/10 bg-soft text-xs uppercase tracking-wide text-navy/60">
            <tr><th class="px-4 py-3">Client</th><th class="px-4 py-3">Type</th><th class="px-4 py-3">Status</th><th class="px-4 py-3">Contact</th><th class="px-4 py-3">City</th></tr>
          </thead>
          <tbody>
            @if (loading()) {
              @for (i of [1,2,3,4]; track i) { <tr><td colspan="5" class="px-4 py-4"><div class="h-4 animate-pulse rounded bg-navy/10"></div></td></tr> }
            } @else {
              @for (c of data()?.items; track c.id) {
                <tr class="border-b border-navy/5 last:border-0 hover:bg-soft/60">
                  <td class="px-4 py-3"><a [routerLink]="['/clients', c.id]" class="font-medium text-navy hover:text-gold-dark">{{ c.displayName }}</a>
                    <p class="text-xs text-navy/60">{{ c.reference }}</p></td>
                  <td class="px-4 py-3">{{ pretty(c.type) }}</td>
                  <td class="px-4 py-3"><span [class]="badge(c.status)">{{ pretty(c.status) }}</span></td>
                  <td class="px-4 py-3 text-navy/70">{{ c.email || c.phone || '-' }}</td>
                  <td class="px-4 py-3 text-navy/70">{{ c.city || '-' }}</td>
                </tr>
              } @empty { <tr><td colspan="5" class="px-4 py-10 text-center text-navy/60">No clients match your search.</td></tr> }
            }
          </tbody>
        </table>
      </div>
      @if (data(); as d) {
        <div class="mt-4 flex items-center justify-between text-sm text-navy/70">
          <span>{{ d.totalElements }} client(s) - page {{ d.page + 1 }} of {{ d.totalPages || 1 }}</span>
          <span class="flex gap-2">
            <button class="lx-btn-ghost" type="button" [disabled]="d.page === 0" (click)="goto(d.page - 1)">Previous</button>
            <button class="lx-btn-ghost" type="button" [disabled]="d.page + 1 >= d.totalPages" (click)="goto(d.page + 1)">Next</button>
          </span>
        </div>
      }
    </section>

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
  protected readonly creating = signal(false);
  private page = 0;

  constructor() {
    merge(this.q.valueChanges.pipe(debounceTime(300)), this.type.valueChanges, this.status.valueChanges)
      .pipe(takeUntilDestroyed()).subscribe(() => { this.page = 0; this.load(); });
    this.load();
  }

  protected badge(s: string): string { return STATUS_BADGE[s] ?? 'lx-badge-neutral'; }
  protected goto(p: number): void { this.page = p; this.load(); }
  protected onSaved(id: string): void { this.creating.set(false); this.router.navigate(['/clients', id]); }

  private load(): void {
    this.loading.set(true);
    const params = new URLSearchParams({ page: String(this.page), size: '15', q: this.q.value.trim(), type: this.type.value, status: this.status.value });
    this.api.get<PageResponse<ClientSummary>>(`/clients?${params}`).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); this.error.set(null); },
      error: (e) => { this.loading.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

import { DatePipe } from '@angular/common';
import { Component, computed, inject, input, signal } from '@angular/core';
import { Router, RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { ClientDetail, HistoryEntry, pretty, STATUS_BADGE } from '../../core/legal-models';
import { Modal } from '../../core/ui/modal';
import { ClientForm } from './client-form';
import { ClientComms } from './client-comms';
import { ClientPrivacy } from './client-privacy';
import { ClientDeleteDialog, DeleteOutcome } from './client-delete-dialog';

@Component({
  selector: 'lx-client-detail',
  imports: [RouterLink, DatePipe, ClientForm, Modal, ClientComms, ClientPrivacy, ClientDeleteDialog],
  template: `
    <section class="mx-auto max-w-5xl">
      <a routerLink="/clients" class="text-sm text-navy/70 hover:text-navy">&larr; All clients</a>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }

      @if (client(); as c) {
        <div class="mt-3 flex flex-wrap items-start justify-between gap-3">
          <div>
            <h1 class="font-serif text-3xl font-semibold text-navy">{{ c.displayName }}</h1>
            <p class="mt-1 flex items-center gap-2 text-sm text-navy/70">{{ c.reference }} <span class="lx-badge-neutral">{{ pretty(c.type) }}</span>
              <span [class]="c.status === 'ACTIVE' ? 'lx-badge-ok' : 'lx-badge-neutral'">{{ pretty(c.status) }}</span></p>
          </div>
          <div class="flex gap-2">
            @if (canWrite() && c.status !== 'ARCHIVED') { <button class="lx-btn-ghost" type="button" (click)="editing.set(true)">Edit</button> }
            @if (canArchive()) {
              @if (c.status === 'ARCHIVED') { <button class="lx-btn-ghost" type="button" (click)="restore()">Restore</button> }
              @if (c.status === 'ARCHIVED' && canDelete()) { <button class="lx-btn-ghost text-danger" type="button" (click)="deleting.set(true)">Delete permanently</button> }
              @else { <button class="lx-btn-ghost" type="button" (click)="confirmArchive.set(true)">Archive</button> }
            }
          </div>
        </div>

        <div class="mt-6 grid gap-4 lg:grid-cols-2">
          <div class="lx-card">
            <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/70">Profile</h2>
            <dl class="mt-3 grid grid-cols-[8rem_1fr] gap-y-2 text-sm">
              @if (c.type === 'INDIVIDUAL') { <dt class="text-navy/70">National ID</dt><dd>{{ c.nationalId || '-' }}</dd> }
              @else { <dt class="text-navy/70">Registration no.</dt><dd>{{ c.registrationNumber || '-' }}</dd> }
              <dt class="text-navy/70">Email</dt><dd>{{ c.email || '-' }}</dd>
              <dt class="text-navy/70">Phone</dt><dd>{{ c.phone || '-' }}</dd>
              <dt class="text-navy/70">Address</dt><dd>{{ [c.address, c.city, c.country].filter(x => x).join(', ') || '-' }}</dd>
              <dt class="text-navy/70">Created</dt><dd>{{ c.createdAt | date: 'medium' }}</dd>
            </dl>
          </div>
          <div class="lx-card">
            <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/70">Matters you can see</h2>
            <ul class="mt-3 divide-y divide-navy/5 text-sm">
              @for (m of c.matters; track m.id) {
                <li class="flex items-center justify-between py-2"><a [routerLink]="['/matters', m.id]" class="text-navy hover:text-gold-dark"><span class="font-medium">{{ m.reference }}</span> {{ m.title }}</a>
                  <span [class]="badge(m.status)">{{ pretty(m.status) }}</span></li>
              } @empty { <li class="py-4 text-navy/70">No matters visible to you.</li> }
            </ul>
          </div>
        </div>

        @if (c.contacts.length) {
          <div class="lx-card mt-4"><h2 class="text-sm font-semibold uppercase tracking-wide text-navy/70">Contact persons</h2>
            <ul class="mt-3 divide-y divide-navy/5 text-sm">
              @for (p of c.contacts; track p.id) { <li class="py-2"><span class="font-medium">{{ p.fullName }}</span>
                {{ p.position ? ' - ' + p.position : '' }} {{ p.primary ? '(primary)' : '' }}<span class="block text-xs text-navy/70">{{ p.email }} {{ p.phone }}</span></li> }
            </ul></div>
        }

        <div class="lx-card mt-4">
          <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/70">History</h2>
          <ul class="mt-3 divide-y divide-navy/5 text-sm">
            @for (h of history(); track h.occurredAt + h.action) {
              <li class="flex justify-between py-2"><span>{{ pretty(h.action) }} <span class="text-navy/70">by {{ h.actorEmail || 'system' }}</span></span>
                <time class="text-xs text-navy/70">{{ h.occurredAt | date: 'medium' }}</time></li>
            } @empty { <li class="py-4 text-navy/70">No history recorded.</li> }
          </ul>
        </div>

        <lx-client-comms [clientId]="c.id" />
        <lx-client-privacy [clientId]="c.id" />

        @if (editing()) { <lx-client-form [client]="c" (closed)="editing.set(false)" (saved)="onSaved($event)" /> }
        @if (deleting()) {
          <lx-client-delete-dialog [client]="c" (closed)="deleting.set(false)" (done)="onDeleted($event)" />
        }
        @if (confirmArchive()) {
          <lx-modal heading="Archive this client?" (closed)="confirmArchive.set(false)">
            <p class="text-sm">{{ c.displayName }} will be hidden from the default list. Archiving is refused while the client has open matters.</p>
            <div class="mt-5 flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="confirmArchive.set(false)">Cancel</button>
              <button class="lx-btn-primary" type="button" (click)="archive()">Archive</button></div>
          </lx-modal>
        }
      } @else if (!error()) { <div class="lx-card mt-6 h-40 animate-pulse"></div> }
    </section>
  `,
})
export class ClientDetailPage {
  readonly id = input.required<string>();
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  protected readonly pretty = pretty;
  protected readonly client = signal<ClientDetail | null>(null);
  protected readonly history = signal<HistoryEntry[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly editing = signal(false);
  protected readonly confirmArchive = signal(false);
  protected readonly deleting = signal(false);
  protected readonly canDelete = computed(() => this.auth.hasAny(['CLIENT_DELETE']));
  protected readonly canWrite = computed(() => this.auth.hasAny(['CLIENT_WRITE']));
  protected readonly canArchive = computed(() => this.auth.hasAny(['CLIENT_ARCHIVE']));

  ngOnInit(): void { this.load(); }
  protected badge(s: string): string { return STATUS_BADGE[s] ?? 'lx-badge-neutral'; }

  private load(): void {
    this.api.get<ClientDetail>(`/clients/${this.id()}`).subscribe({
      next: (c) => this.client.set(c), error: (e) => this.error.set(errorMessage(e)),
    });
    this.api.get<HistoryEntry[]>(`/clients/${this.id()}/history`).subscribe({ next: (h) => this.history.set(h), error: () => this.history.set([]) });
  }

  protected onSaved(c: ClientDetail): void { this.editing.set(false); this.client.set(c); this.notice.set('Client saved.'); this.load(); }

  protected archive(): void {
    this.confirmArchive.set(false);
    this.api.post<ClientDetail>(`/clients/${this.id()}/archive`).subscribe({
      next: () => { this.notice.set('Client archived.'); this.error.set(null); this.load(); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected onDeleted(o: DeleteOutcome): void {
    this.deleting.set(false);
    if (o === 'DELETED') { this.router.navigate(['/clients']); return; }
    this.notice.set('Deletion sent for approval. The client stays archived until it is approved.');
  }

  protected restore(): void {
    this.api.post<ClientDetail>(`/clients/${this.id()}/restore`).subscribe({
      next: () => { this.notice.set('Client restored.'); this.error.set(null); this.load(); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }
}

import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { FormBuilder, FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { debounceTime, merge } from 'rxjs';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { PageResponse, RoleDto, UserDto } from '../../core/models';
import { Modal } from '../../core/ui/modal';
import { Pager } from '../../core/ui/pager';
import { RowAction, RowMenu } from '../../core/ui/row-menu';
import { LxSelect } from '../../core/ui/lx-select';

const STATUS_STYLE: Record<string, string> = {
  ACTIVE: 'lx-badge-ok', PENDING: 'lx-badge-neutral', DISABLED: 'lx-badge-bad', LOCKED: 'lx-badge-bad',
};

@Component({
  selector: 'lx-users',
  imports: [LxSelect, Pager, RowMenu, ReactiveFormsModule, DatePipe, Modal],
  template: `
    <section class="mx-auto max-w-7xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Users</h1>
          <p class="text-navy/70">Manage who can sign in and what they can do.</p></div>
        @if (canManage()) { <button class="lx-btn-primary" type="button" (click)="openCreate()">Invite user</button> }
      </div>

      <div class="mt-6 flex flex-wrap gap-3">
        <input class="lx-input max-w-xs" type="search" [formControl]="q" placeholder="Search name or email" aria-label="Search users" />
        <select class="lx-input max-w-[10rem]" [formControl]="status" aria-label="Filter by status">
          <option value="">All statuses</option><option value="ACTIVE">Active</option><option value="PENDING">Pending</option><option value="DISABLED">Disabled</option>
        </select>
      </div>

      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <div class="lx-card mt-4 overflow-x-auto p-0">
        <table class="lx-table">
          <thead class="border-b border-navy/10 bg-soft text-xs uppercase tracking-wide text-navy/70">
            <tr><th class="px-4 py-3">User</th><th class="px-4 py-3">Roles</th><th class="px-4 py-3">Status</th><th class="px-4 py-3">MFA</th>
                <th class="px-4 py-3">Last sign-in</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr>
          </thead>
          <tbody>
            @if (loading()) {
              @for (i of [1,2,3,4]; track i) { <tr><td colspan="6" class="px-4 py-4"><div class="h-4 animate-pulse rounded bg-navy/10"></div></td></tr> }
            } @else {
              @for (u of data()?.items; track u.id) {
                <tr class="border-b border-navy/5 last:border-0">
                  <td class="px-4 py-3"><p class="font-medium">{{ u.fullName }}</p><p class="text-xs text-navy/70">{{ u.email }}</p></td>
                  <td class="px-4 py-3"><span class="flex flex-wrap gap-1">@for (r of u.roles; track r) { <span class="lx-badge-neutral">{{ pretty(r) }}</span> }</span></td>
                  <td class="px-4 py-3"><span [class]="style(u.status)">{{ pretty(u.status) }}</span></td>
                  <td class="px-4 py-3">{{ u.mfaEnabled ? 'On' : 'Off' }}</td>
                  <td class="px-4 py-3 text-navy/70">{{ u.lastLoginAt ? (u.lastLoginAt | date: 'medium') : 'Never' }}</td>
                  <td class="lx-actions">
                    @if (canManage()) { <lx-row-menu [actions]="actionsFor(u)" [label]="'Actions for ' + u.fullName" (selected)="onAction(u, $event)" /> }
                  </td>
                </tr>
              } @empty { <tr><td colspan="6" class="px-4 py-10 text-center text-navy/70">No users match your filters.</td></tr> }
            }
          </tbody>
        </table>
        @if (data(); as d) { <lx-pager [page]="d.page" [size]="size()" [total]="d.totalElements" (pageChange)="goto($event)" (sizeChange)="setSize($event)" /> }
      </div>
    </section>

    @if (creating()) {
      <lx-modal heading="Invite a user" (closed)="creating.set(false)">
        <form [formGroup]="createForm" (ngSubmit)="create()" class="space-y-4" novalidate>
          <div><label class="lx-label" for="cu-name">Full name</label><input id="cu-name" class="lx-input" formControlName="fullName" /></div>
          <div><label class="lx-label" for="cu-email">Email</label><input id="cu-email" class="lx-input" type="email" formControlName="email" /></div>
          <div><label class="lx-label" for="cu-phone">Phone (optional)</label><input id="cu-phone" class="lx-input" formControlName="phone" /></div>
          <fieldset><legend class="lx-label">Roles</legend>
            @for (r of roles(); track r.code) {
              <label class="mr-4 inline-flex items-center gap-2 text-sm"><input type="checkbox" [checked]="picked().has(r.code)" (change)="toggle(r.code)" />{{ r.name }}</label>
            }
          </fieldset>
          <p class="text-xs text-navy/70">They receive an email link to set their own password.</p>
          @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="creating.set(false)">Cancel</button>
            <button class="lx-btn-primary" type="submit" [disabled]="busy()">Send invite</button></div>
        </form>
      </lx-modal>
    }

    @if (editing(); as u) {
      <lx-modal [heading]="'Roles for ' + u.fullName" (closed)="editing.set(null)">
        <div class="space-y-2">
          @for (r of roles(); track r.code) {
            <label class="flex items-start gap-2 text-sm"><input class="mt-1" type="checkbox" [checked]="picked().has(r.code)" (change)="toggle(r.code)" />
              <span><span class="font-medium">{{ r.name }}</span><span class="block text-xs text-navy/70">{{ r.description }}</span></span></label>
          }
        </div>
        @if (formError()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
        <div class="mt-5 flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="editing.set(null)">Cancel</button>
          <button class="lx-btn-primary" type="button" [disabled]="busy() || picked().size === 0" (click)="saveRoles(u)">Save roles</button></div>
      </lx-modal>
    }

    @if (confirm(); as c) {
      <lx-modal heading="Please confirm" (closed)="confirm.set(null)">
        <p class="text-sm">{{ c.message }}</p>
        <div class="mt-5 flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="confirm.set(null)">Cancel</button>
          <button class="lx-btn-primary" type="button" (click)="runConfirm()">Confirm</button></div>
      </lx-modal>
    }
  `,
})
export class Users {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly me = this.auth.user;
  protected readonly canManage = computed(() => this.auth.hasAny(['USER_MANAGE']));
  protected readonly q = new FormControl('', { nonNullable: true });
  protected readonly status = new FormControl('', { nonNullable: true });
  protected readonly data = signal<PageResponse<UserDto> | null>(null);
  protected readonly roles = signal<RoleDto[]>([]);
  protected readonly loading = signal(true);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly creating = signal(false);
  protected readonly editing = signal<UserDto | null>(null);
  protected readonly confirm = signal<{ message: string; action: () => void } | null>(null);
  protected readonly picked = signal<Set<string>>(new Set());
  private page = 0;

  protected readonly createForm = this.fb.group({
    fullName: ['', [Validators.required, Validators.maxLength(150)]],
    email: ['', [Validators.required, Validators.email]],
    phone: [''],
  });

  constructor() {
    merge(this.q.valueChanges.pipe(debounceTime(300)), this.status.valueChanges).pipe(takeUntilDestroyed()).subscribe(() => { this.page = 0; this.load(); });
    this.api.get<RoleDto[]>('/roles').subscribe({ // client portal access is granted from the client's page, so it is not a role to pick here
      next: (r) => this.roles.set(r.filter((x) => x.code !== 'CLIENT')), error: () => this.roles.set([]) });
    this.load();
  }

  protected actionsFor(u: UserDto): RowAction[] {
    const self = u.id === this.me()?.id;
    const list: RowAction[] = [{ id: 'roles', label: 'Edit roles', icon: 'key' }];
    if (u.status === 'PENDING') list.push({ id: 'resend', label: 'Resend invite', icon: 'mail' });
    if (u.status === 'DISABLED') list.push({ id: 'enable', label: 'Enable account', icon: 'check' });
    else if (!self) list.push({ id: 'disable', label: 'Disable account', icon: 'ban' });
    if (u.mfaEnabled) list.push({ id: 'mfa', label: 'Reset MFA', icon: 'refresh' });
    if (!self) list.push({ id: 'delete', label: 'Delete user', icon: 'trash', danger: true });
    return list;
  }

  protected onAction(u: UserDto, id: string): void {
    switch (id) {
      case 'roles': this.openRoles(u); break;
      case 'resend': this.resend(u); break;
      case 'enable': this.setStatus(u, 'ACTIVE'); break;
      case 'disable': this.ask('Disable ' + u.fullName + '? They will be signed out immediately.', () => this.setStatus(u, 'DISABLED')); break;
      case 'mfa': this.ask('Reset MFA for ' + u.fullName + '? They will need to enrol again.', () => this.resetMfa(u)); break;
      case 'delete': this.ask('Permanently delete ' + u.fullName + '? Only accounts that have not been used anywhere can be deleted; otherwise disable them instead.', () => this.remove(u)); break;
    }
  }

  protected style(s: string): string { return STATUS_STYLE[s] ?? 'lx-badge-neutral'; }
  protected pretty(s: string): string { return s.replace(/_/g, ' ').toLowerCase().replace(/^\w/, (c) => c.toUpperCase()); }
  protected readonly size = signal(10);
  protected goto(p: number): void { this.page = p; this.load(); }
  protected setSize(n: number): void { this.size.set(n); this.page = 0; this.load(); }

  protected load(): void {
    this.loading.set(true);
    const params = new URLSearchParams({ page: String(this.page), size: String(this.size()), q: this.q.value.trim(), status: this.status.value });
    this.api.get<PageResponse<UserDto>>(`/users?${params}`).subscribe({
      next: (d) => { this.data.set(d); this.loading.set(false); this.error.set(null); },
      error: (e) => { this.loading.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected toggle(code: string): void {
    const s = new Set(this.picked());
    if (s.has(code)) s.delete(code); else s.add(code);
    this.picked.set(s);
  }

  protected openCreate(): void { this.createForm.reset(); this.picked.set(new Set()); this.formError.set(null); this.creating.set(true); }
  protected openRoles(u: UserDto): void { this.picked.set(new Set(u.roles)); this.formError.set(null); this.editing.set(u); }

  protected create(): void {
    if (this.createForm.invalid || this.picked().size === 0) { this.createForm.markAllAsTouched(); this.formError.set('Fill in all fields and choose at least one role.'); return; }
    this.busy.set(true);
    this.api.post<UserDto>('/users', { ...this.createForm.getRawValue(), roleCodes: [...this.picked()] }).subscribe({
      next: (u) => { this.busy.set(false); this.creating.set(false); this.flash(`Invitation sent to ${u.email}.`); this.load(); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }

  protected saveRoles(u: UserDto): void {
    this.busy.set(true);
    this.api.put<UserDto>(`/users/${u.id}/roles`, { roleCodes: [...this.picked()] }).subscribe({
      next: () => { this.busy.set(false); this.editing.set(null); this.flash('Roles updated.'); this.load(); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }

  protected setStatus(u: UserDto, status: 'ACTIVE' | 'DISABLED'): void {
    this.api.post(`/users/${u.id}/status`, { status }).subscribe({
      next: () => { this.flash(status === 'ACTIVE' ? `${u.fullName} enabled.` : `${u.fullName} disabled.`); this.load(); },
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected remove(u: UserDto): void {
    this.api.delete(`/users/${u.id}`).subscribe({
      next: () => { this.flash(`${u.fullName} deleted.`); this.load(); },
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected resetMfa(u: UserDto): void {
    this.api.post(`/users/${u.id}/mfa/reset`).subscribe({
      next: () => { this.flash(`MFA reset for ${u.fullName}.`); this.load(); },
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected resend(u: UserDto): void {
    this.api.post(`/users/${u.id}/invite`).subscribe({
      next: () => this.flash(`Invitation re-sent to ${u.email}.`),
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected ask(message: string, action: () => void): void { this.confirm.set({ message, action }); }
  protected runConfirm(): void { const c = this.confirm(); this.confirm.set(null); c?.action(); }
  private flash(msg: string): void { this.notice.set(msg); setTimeout(() => this.notice.set(null), 5000); }
}

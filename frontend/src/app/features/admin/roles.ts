import { Component, computed, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { PermissionDto, RoleDto } from '../../core/models';
import { Modal } from '../../core/ui/modal';

const PROTECTED = ['USER_MANAGE', 'ROLE_MANAGE'];

@Component({
  selector: 'lx-roles',
  imports: [ReactiveFormsModule, Modal],
  template: `
    <section class="mx-auto max-w-[110rem]" aria-labelledby="roles-title">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 id="roles-title" class="font-serif text-2xl font-semibold text-navy sm:text-3xl">Roles & permissions</h1>
          <p class="text-sm text-navy/70">Changes apply immediately and are recorded in the audit log.</p></div>
        @if (canManage()) { <button class="lx-btn-primary" type="button" (click)="openCreate()">New role</button> }
      </div>
      @if (notice()) { <p class="mt-3 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }
      @if (error()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <ul class="mt-4 flex flex-wrap gap-2" aria-label="Roles">
        @for (r of roles(); track r.id) {
          <li><button type="button" class="rounded-lg px-3 py-1.5 text-left text-sm ring-1 ring-navy/15 transition hover:bg-soft"
                      [class.bg-navy]="selected()?.id === r.id" [class.text-white]="selected()?.id === r.id" [class.ring-navy]="selected()?.id === r.id"
                      [attr.aria-pressed]="selected()?.id === r.id" (click)="select(r)">
            <span class="font-medium">{{ r.name }}</span>
            <span class="ml-1 text-xs opacity-70">{{ r.permissions.length }}{{ r.systemRole ? ' · system' : '' }}</span></button></li>
        }
      </ul>

      <div class="lx-card mt-3 !p-4">
        @if (selected(); as role) {
          <div class="flex flex-wrap items-start justify-between gap-3">
            <div><h2 class="text-lg font-semibold">{{ role.name }}</h2><p class="text-sm text-navy/70">{{ role.description }}</p></div>
            @if (canManage()) { <button class="lx-btn-primary" type="button" [disabled]="!dirty() || busy()" (click)="save(role)">Save changes</button> }
          </div>
          <!-- Every permission on one screen: modules flow into as many columns as the width allows. Hover a code for its description. -->
          <div class="mt-3 gap-x-8 [column-fill:balance] sm:columns-2 lg:columns-3 2xl:columns-4">
            @for (m of modules(); track m.module) {
              <fieldset class="mb-3 break-inside-avoid"><legend class="text-[0.6875rem] font-semibold uppercase tracking-wide text-gold-dark">{{ m.module }}</legend>
                <div class="mt-1 space-y-0.5">
                  @for (p of m.items; track p.code) {
                    <label class="flex items-center gap-2 rounded px-1 py-0.5 text-xs hover:bg-soft" [attr.title]="p.description">
                      <input type="checkbox" [checked]="draft().has(p.code)" [disabled]="!canManage() || locked(role, p.code)" (change)="toggle(p.code)" />
                      <span class="font-mono">{{ p.code }}</span><span class="sr-only">{{ p.description }}</span>
                    </label>
                  }
                </div>
              </fieldset>
            }
          </div>
          @if (role.code === 'ADMINISTRATOR') { <p class="mt-1 text-xs text-navy/60">USER_MANAGE and ROLE_MANAGE are locked on this role so administration can never be lost.</p> }
        } @else { <p class="text-sm text-navy/60">Select a role to view its permissions.</p> }
      </div>
    </section>

    @if (creating()) {
      <lx-modal heading="New role" (closed)="creating.set(false)">
        <form [formGroup]="form" (ngSubmit)="create()" class="space-y-4" novalidate>
          <div><label class="lx-label" for="rc">Code</label><input id="rc" class="lx-input font-mono" formControlName="code" placeholder="e.g. PARALEGAL" />
            <p class="mt-1 text-xs text-navy/60">3-60 upper-case letters, digits or underscores.</p></div>
          <div><label class="lx-label" for="rn">Name</label><input id="rn" class="lx-input" formControlName="name" /></div>
          <div><label class="lx-label" for="rd">Description</label><input id="rd" class="lx-input" formControlName="description" /></div>
          @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="creating.set(false)">Cancel</button>
            <button class="lx-btn-primary" type="submit" [disabled]="busy()">Create role</button></div>
        </form>
      </lx-modal>
    }
  `,
})
export class Roles {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;

  protected readonly canManage = computed(() => this.auth.hasAny(['ROLE_MANAGE']));
  protected readonly roles = signal<RoleDto[]>([]);
  protected readonly permissions = signal<PermissionDto[]>([]);
  protected readonly selected = signal<RoleDto | null>(null);
  protected readonly draft = signal<Set<string>>(new Set());
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly creating = signal(false);

  protected readonly form = this.fb.group({
    code: ['', [Validators.required, Validators.pattern(/^[A-Z][A-Z0-9_]{2,59}$/)]],
    name: ['', [Validators.required, Validators.maxLength(100)]],
    description: [''],
  });

  protected readonly modules = computed(() => {
    const by = new Map<string, PermissionDto[]>();
    for (const p of this.permissions()) by.set(p.module, [...(by.get(p.module) ?? []), p]);
    return [...by].map(([module, items]) => ({ module, items }));
  });
  protected readonly dirty = computed(() => {
    const r = this.selected();
    if (!r) return false;
    const d = this.draft();
    return d.size !== r.permissions.length || r.permissions.some((p) => !d.has(p));
  });

  constructor() {
    this.api.get<PermissionDto[]>('/permissions').subscribe({ next: (p) => this.permissions.set(p), error: (e) => this.error.set(errorMessage(e)) });
    this.reload();
  }

  protected locked(role: RoleDto, code: string): boolean { return role.code === 'ADMINISTRATOR' && PROTECTED.includes(code); }
  protected select(r: RoleDto): void { this.selected.set(r); this.draft.set(new Set(r.permissions)); }
  protected toggle(code: string): void {
    const s = new Set(this.draft());
    if (s.has(code)) s.delete(code); else s.add(code);
    this.draft.set(s);
  }

  private reload(selectId?: string): void {
    this.api.get<RoleDto[]>('/roles').subscribe({
      next: (rs) => {
        this.roles.set(rs);
        const keep = rs.find((r) => r.id === (selectId ?? this.selected()?.id)) ?? rs[0];
        if (keep) this.select(keep);
      },
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected save(role: RoleDto): void {
    this.busy.set(true);
    this.api.put<RoleDto>(`/roles/${role.id}/permissions`, { permissionCodes: [...this.draft()] }).subscribe({
      next: () => { this.busy.set(false); this.flash(`Permissions saved for ${role.name}.`); this.reload(role.id); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected openCreate(): void { this.form.reset(); this.formError.set(null); this.creating.set(true); }
  protected create(): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); this.formError.set('Enter a valid code and name.'); return; }
    this.busy.set(true);
    this.api.post<RoleDto>('/roles', this.form.getRawValue()).subscribe({
      next: (r) => { this.busy.set(false); this.creating.set(false); this.flash(`Role ${r.name} created.`); this.reload(r.id); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }

  private flash(msg: string): void { this.notice.set(msg); setTimeout(() => this.notice.set(null), 5000); }
}

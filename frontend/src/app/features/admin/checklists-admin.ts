import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';
import { Modal } from '../../core/ui/modal';

interface Step { title: string; dueInDays: number | null; priority: string }
interface Template { id: string; name: string; description: string | null; active: boolean; items: Step[] }

/** Matter checklists: named lists of standard steps. Applying one to a matter creates a task for each step. */
@Component({
  selector: 'lx-checklists-admin',
  imports: [Modal],
  template: `
    <section class="mx-auto max-w-4xl">
      <div class="flex flex-wrap items-center justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Matter checklists</h1>
          <p class="text-navy/70">Standard steps for a kind of matter. Lawyers apply a checklist to a matter and the steps become tasks with due dates counted from that day.</p></div>
        <button class="lx-btn-primary" type="button" (click)="edit(null)">New checklist</button>
      </div>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm" role="status">{{ notice() }}</p> }
      <div class="lx-card mt-4 overflow-x-auto p-0">
        <table class="lx-table">
          <thead><tr><th class="px-4 py-3">Checklist</th><th class="px-4 py-3">Steps</th><th class="px-4 py-3">Status</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr></thead>
          <tbody>
            @for (t of items(); track t.id) {
              <tr>
                <td class="px-4 py-3"><p class="font-medium">{{ t.name }}</p>@if (t.description) { <p class="text-xs text-navy/60">{{ t.description }}</p> }</td>
                <td class="px-4 py-3">{{ t.items.length }}</td>
                <td class="px-4 py-3"><span [class]="t.active ? 'lx-badge-ok' : 'lx-badge-neutral'">{{ t.active ? 'On' : 'Off' }}</span></td>
                <td class="px-4 py-3 text-right"><button class="lx-btn-ghost" type="button" (click)="edit(t)">Edit</button></td>
              </tr>
            } @empty { <tr><td class="px-4 py-6 text-center text-navy/60" colspan="4">No checklists yet.</td></tr> }
          </tbody>
        </table>
      </div>

      @if (editing()) {
        <lx-modal [heading]="editId ? 'Edit checklist' : 'New checklist'" [wide]="true" (closed)="editing.set(false)">
          <form (submit)="$event.preventDefault(); save()" class="space-y-3" novalidate>
            <div><label class="lx-label" for="ck-name">Name</label><input id="ck-name" class="lx-input" maxlength="120" [value]="name()" (input)="name.set($any($event.target).value)" /></div>
            <div><label class="lx-label" for="ck-desc">Short description</label><input id="ck-desc" class="lx-input" maxlength="300" [value]="description()" (input)="description.set($any($event.target).value)" /></div>
            <fieldset class="space-y-2"><legend class="lx-label">Steps</legend>
              @for (s of steps(); track $index) {
                <div class="grid grid-cols-[1fr_5rem_7rem_auto] items-end gap-2" role="group" [attr.aria-label]="'Step ' + ($index + 1)">
                  <input class="lx-input" maxlength="200" placeholder="What has to be done" aria-label="Step title" [value]="s.title" (input)="set($index, 'title', $any($event.target).value)" />
                  <input class="lx-input" inputmode="numeric" placeholder="Days" aria-label="Due after days" [value]="s.dueInDays ?? ''" (input)="set($index, 'dueInDays', $any($event.target).value)" />
                  <select class="lx-input" aria-label="Priority" [value]="s.priority" (change)="set($index, 'priority', $any($event.target).value)">
                    <option value="LOW">Low</option><option value="NORMAL">Normal</option><option value="HIGH">High</option><option value="URGENT">Urgent</option>
                  </select>
                  <span class="flex gap-1">
                    <button type="button" class="lx-btn-ghost" aria-label="Move up" [disabled]="$index === 0" (click)="move($index, -1)">&uarr;</button>
                    <button type="button" class="lx-btn-ghost" aria-label="Move down" [disabled]="$index === steps().length - 1" (click)="move($index, 1)">&darr;</button>
                    <button type="button" class="lx-btn-ghost" aria-label="Remove step" (click)="remove($index)">&times;</button>
                  </span>
                </div>
              }
              <button type="button" class="lx-btn-ghost" (click)="add()">Add a step</button>
              <p class="text-xs text-navy/70">Days is how long after the checklist is applied the task is due. Leave it empty for no due date.</p>
            </fieldset>
            <label class="flex items-center gap-2 text-sm"><input type="checkbox" [checked]="active()" (change)="active.set($any($event.target).checked)" /> Available to lawyers</label>
            @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
            <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="editing.set(false)">Cancel</button><button class="lx-btn-primary" type="submit" [disabled]="busy()">Save</button></div>
          </form>
        </lx-modal>
      }
    </section>
  `,
})
export class ChecklistsAdmin {
  private readonly api = inject(ApiService);
  protected readonly items = signal<Template[]>([]);
  protected readonly editing = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly name = signal('');
  protected readonly description = signal('');
  protected readonly active = signal(true);
  protected readonly steps = signal<Step[]>([]);
  protected editId: string | null = null;

  constructor() { this.load(); }

  private load(): void {
    this.api.get<Template[]>('/checklists/manage').subscribe({ next: (t) => this.items.set(t), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected edit(t: Template | null): void {
    this.editId = t?.id ?? null;
    this.name.set(t?.name ?? '');
    this.description.set(t?.description ?? '');
    this.active.set(t?.active ?? true);
    this.steps.set(t ? t.items.map((s) => ({ ...s })) : [{ title: '', dueInDays: null, priority: 'NORMAL' }]);
    this.formError.set(null);
    this.editing.set(true);
  }

  protected add(): void { this.steps.update((l) => [...l, { title: '', dueInDays: null, priority: 'NORMAL' }]); }
  protected remove(i: number): void { this.steps.update((l) => l.filter((_, k) => k !== i)); }
  protected move(i: number, by: number): void {
    this.steps.update((l) => { const c = [...l]; [c[i], c[i + by]] = [c[i + by], c[i]]; return c; });
  }
  protected set(i: number, field: keyof Step, value: string): void {
    this.steps.update((l) => l.map((s, k) => k !== i ? s : { ...s, [field]: field === 'dueInDays' ? (value.trim() === '' ? null : Number(value)) : value }));
  }

  protected save(): void {
    const steps = this.steps().filter((s) => s.title.trim());
    if (!this.name().trim() || !steps.length) { this.formError.set('Give the checklist a name and at least one step.'); return; }
    if (steps.some((s) => s.dueInDays !== null && (!Number.isInteger(s.dueInDays) || s.dueInDays < 0 || s.dueInDays > 730))) {
      this.formError.set('Days must be a whole number from 0 to 730, or empty.'); return;
    }
    this.busy.set(true);
    const body = { name: this.name().trim(), description: this.description().trim() || null, active: this.active(), items: steps };
    const call = this.editId ? this.api.put(`/checklists/${this.editId}`, body) : this.api.post('/checklists', body);
    call.subscribe({
      next: () => { this.busy.set(false); this.editing.set(false); this.notice.set('Checklist saved.'); this.load(); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }
}

import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { Modal } from '../../core/ui/modal';

interface Template { id: string; name: string; description: string | null; body: string; active: boolean; updatedAt: string }
interface Placeholder { key: string; label: string }

/** Letter templates: text with {{placeholders}} that lawyers fill from a matter and save as a PDF document. */
@Component({
  selector: 'lx-letter-templates',
  imports: [ReactiveFormsModule, Modal],
  template: `
    <section class="mx-auto max-w-4xl">
      <div class="flex flex-wrap items-center justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Letter templates</h1>
          <p class="text-navy/70">Standard letters with blanks such as the client name and matter reference. Lawyers fill them from a matter and save them as PDF documents.</p></div>
        <button class="lx-btn-primary" type="button" (click)="edit(null)">New template</button>
      </div>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm" role="status">{{ notice() }}</p> }
      <div class="lx-card mt-4 overflow-x-auto p-0">
        <table class="lx-table">
          <thead><tr><th class="px-4 py-3">Template</th><th class="px-4 py-3">Status</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr></thead>
          <tbody>
            @for (t of items(); track t.id) {
              <tr>
                <td class="px-4 py-3"><p class="font-medium">{{ t.name }}</p>@if (t.description) { <p class="text-xs text-navy/60">{{ t.description }}</p> }</td>
                <td class="px-4 py-3"><span [class]="t.active ? 'lx-badge-success' : 'lx-badge-neutral'">{{ t.active ? 'On' : 'Off' }}</span></td>
                <td class="px-4 py-3 text-right"><button class="lx-btn-ghost" type="button" (click)="edit(t)">Edit</button></td>
              </tr>
            } @empty { <tr><td class="px-4 py-6 text-center text-navy/60" colspan="3">No templates yet.</td></tr> }
          </tbody>
        </table>
      </div>

      @if (editing()) {
        <lx-modal [heading]="editId ? 'Edit template' : 'New template'" [wide]="true" (closed)="editing.set(false)">
          <form [formGroup]="form" (ngSubmit)="save()" class="space-y-3" novalidate>
            <div><label class="lx-label" for="lt-name">Name</label><input id="lt-name" class="lx-input" formControlName="name" maxlength="120" /></div>
            <div><label class="lx-label" for="lt-desc">Short description</label><input id="lt-desc" class="lx-input" formControlName="description" maxlength="300" /></div>
            <div><label class="lx-label" for="lt-body">Letter text</label><textarea id="lt-body" class="lx-input font-mono text-sm" rows="12" formControlName="body" maxlength="20000"></textarea>
              <p class="mt-1 text-xs text-navy/70">Leave a blank line between paragraphs. Blanks you can use:</p>
              <p class="mt-1 flex flex-wrap gap-1" aria-label="Blanks you can use">
                @for (p of placeholders(); track p.key) { <button type="button" class="lx-badge-neutral" [title]="p.label" (click)="insert(p.key)">{{ token(p.key) }}</button> }
              </p></div>
            <label class="flex items-center gap-2 text-sm"><input type="checkbox" formControlName="active" /> Available to lawyers</label>
            @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
            <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="editing.set(false)">Cancel</button><button class="lx-btn-primary" type="submit" [disabled]="busy()">Save</button></div>
          </form>
        </lx-modal>
      }
    </section>
  `,
})
export class LetterTemplates {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly items = signal<Template[]>([]);
  protected readonly placeholders = signal<Placeholder[]>([]);
  protected readonly editing = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected editId: string | null = null;
  protected readonly form = this.fb.group({ name: ['', Validators.required], description: [''], body: ['', Validators.required], active: [true] });

  constructor() {
    this.load();
    this.api.get<Placeholder[]>('/letter-templates/placeholders').subscribe({ next: (p) => this.placeholders.set(p), error: () => this.placeholders.set([]) });
  }

  private load(): void {
    this.api.get<Template[]>('/letter-templates/manage').subscribe({ next: (t) => this.items.set(t), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected edit(t: Template | null): void {
    this.editId = t?.id ?? null;
    this.form.reset({ name: t?.name ?? '', description: t?.description ?? '', body: t?.body ?? '', active: t?.active ?? true });
    this.formError.set(null);
    this.editing.set(true);
  }

  protected token(key: string): string { return '{{' + key + '}}'; }

  protected insert(key: string): void {
    const c = this.form.controls.body;
    c.setValue(c.value + `{{${key}}}`);
  }

  protected save(): void {
    if (this.form.invalid) { this.formError.set('Give the template a name and some text.'); return; }
    this.busy.set(true);
    const v = this.form.getRawValue();
    const body = { name: v.name, description: v.description || null, body: v.body, active: v.active };
    const call = this.editId ? this.api.put(`/letter-templates/${this.editId}`, body) : this.api.post('/letter-templates', body);
    call.subscribe({
      next: () => { this.busy.set(false); this.editing.set(false); this.notice.set('Template saved.'); this.load(); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }
}

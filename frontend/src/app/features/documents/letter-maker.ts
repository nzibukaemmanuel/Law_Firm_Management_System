import { Component, inject, input, output, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';
import { Modal } from '../../core/ui/modal';

interface Template { id: string; name: string; description: string | null }
interface Preview { title: string; text: string; missing: string[] }

/** Writes a letter on a matter from a template: pick one, check the filled-in text, then save it as a PDF document. */
@Component({
  selector: 'lx-letter-maker',
  imports: [Modal],
  template: `
    <button class="lx-btn-ghost" type="button" (click)="open()">Create from template</button>
    @if (opened()) {
      <lx-modal heading="Create a letter from a template" [wide]="true" (closed)="opened.set(false)">
        <div class="space-y-3">
          @if (error()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
          @if (loaded() && !templates().length) { <p class="text-sm text-navy/70">No letter templates yet. An administrator can add them under Letter templates.</p> }
          @if (templates().length) {
            <div><label class="lx-label" for="lm-t">Template</label>
              <select id="lm-t" class="lx-input" (change)="choose($any($event.target).value)">
                <option value="">Choose a template</option>
                @for (t of templates(); track t.id) { <option [value]="t.id">{{ t.name }}</option> }
              </select></div>
            <div><label class="lx-label" for="lm-title">Document title (optional)</label>
              <input id="lm-title" class="lx-input" maxlength="250" [value]="title()" (input)="title.set($any($event.target).value)" /></div>
          }
          @if (preview(); as p) {
            @if (p.missing.length) {
              <p class="rounded-lg border border-gold/50 bg-gold/10 p-3 text-sm" role="status">Nothing is recorded yet for: {{ p.missing.join(', ') }}. Those parts will be empty.</p>
            }
            <pre class="max-h-80 overflow-auto whitespace-pre-wrap rounded-lg bg-soft p-4 font-sans text-sm" aria-label="Letter preview">{{ p.text }}</pre>
          }
          <div class="flex justify-end gap-2">
            <button class="lx-btn-ghost" type="button" (click)="opened.set(false)">Cancel</button>
            <button class="lx-btn-primary" type="button" [disabled]="!preview() || busy()" (click)="create()">Save as PDF document</button>
          </div>
        </div>
      </lx-modal>
    }
  `,
})
export class LetterMaker {
  private readonly api = inject(ApiService);
  readonly matterId = input.required<string>();
  readonly created = output<void>();

  protected readonly opened = signal(false);
  protected readonly loaded = signal(false);
  protected readonly templates = signal<Template[]>([]);
  protected readonly preview = signal<Preview | null>(null);
  protected readonly title = signal('');
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  private templateId = '';

  protected open(): void {
    this.opened.set(true);
    this.error.set(null);
    this.preview.set(null);
    this.title.set('');
    this.templateId = '';
    this.api.get<Template[]>('/letter-templates').subscribe({
      next: (t) => { this.templates.set(t); this.loaded.set(true); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected choose(id: string): void {
    this.templateId = id;
    this.preview.set(null);
    if (id) this.show();
  }

  private show(): void {
    this.error.set(null);
    this.api.post<Preview>(`/matters/${this.matterId()}/letters/preview`, { templateId: this.templateId, title: this.title().trim() || null }).subscribe({
      next: (p) => this.preview.set(p), error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected create(): void {
    this.busy.set(true);
    this.api.post(`/matters/${this.matterId()}/letters`, { templateId: this.templateId, title: this.title().trim() || null }).subscribe({
      next: () => { this.busy.set(false); this.opened.set(false); this.created.emit(); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

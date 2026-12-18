import { DatePipe } from '@angular/common';
import { Component, inject, input, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiService, errorMessage } from '../../core/api.service';
import { Modal } from '../../core/ui/modal';

interface Step { title: string; dueInDays: number | null; priority: string }
interface Template { id: string; name: string; description: string | null; items: Step[] }
interface Run { templateId: string; templateName: string; taskCount: number; appliedBy: string; appliedAt: string }

/** Standard steps for a matter: applying a checklist makes one task per step for the lead lawyer. */
@Component({
  selector: 'lx-matter-checklist',
  imports: [Modal, DatePipe, RouterLink],
  template: `
    <div class="lx-card mt-4" aria-label="Checklists">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <h2 class="text-lg font-semibold">Checklists</h2>
        <button class="lx-btn-ghost" type="button" (click)="open()">Apply a checklist</button>
      </div>
      @if (notice()) { <p class="mt-2 rounded-lg bg-success/10 p-3 text-sm" role="status">{{ notice() }} <a routerLink="/tasks" class="underline">See the tasks</a></p> }
      <ul class="mt-2 divide-y divide-navy/5 text-sm">
        @for (r of runs(); track $index) {
          <li class="py-2">{{ r.templateName }} <span class="text-navy/60">- {{ r.taskCount }} tasks, {{ r.appliedBy }}, {{ r.appliedAt | date: 'd MMM y' }}</span></li>
        } @empty { <li class="py-2 text-navy/70">No checklist applied yet.</li> }
      </ul>
    </div>
    @if (opened()) {
      <lx-modal heading="Apply a checklist" (closed)="opened.set(false)">
        <div class="space-y-3">
          @if (error()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
          @if (loaded() && !templates().length) { <p class="text-sm text-navy/70">No checklists yet. An administrator can add them under Matter checklists.</p> }
          @if (templates().length) {
            <div><label class="lx-label" for="ck-t">Checklist</label>
              <select id="ck-t" class="lx-input" (change)="choose($any($event.target).value)">
                <option value="">Choose a checklist</option>
                @for (t of templates(); track t.id) { <option [value]="t.id">{{ t.name }}</option> }
              </select></div>
          }
          @if (chosen(); as c) {
            <ol class="list-decimal space-y-1 pl-5 text-sm" aria-label="Steps">
              @for (s of c.items; track $index) { <li>{{ s.title }} <span class="text-navy/60">{{ s.dueInDays === null ? 'no due date' : s.dueInDays === 0 ? 'due today' : 'due in ' + s.dueInDays + ' days' }}</span></li> }
            </ol>
            <p class="text-xs text-navy/70">One task per step will be made for the lead lawyer.</p>
            @if (already()) { <p class="rounded-lg border border-gold/50 bg-gold/10 p-3 text-sm" role="status">This checklist was already applied to this matter. Applying it again makes the tasks again.</p> }
          }
          <div class="flex justify-end gap-2">
            <button class="lx-btn-ghost" type="button" (click)="opened.set(false)">Cancel</button>
            <button class="lx-btn-primary" type="button" [disabled]="!chosen() || busy()" (click)="apply()">{{ already() ? 'Apply again' : 'Create the tasks' }}</button>
          </div>
        </div>
      </lx-modal>
    }
  `,
})
export class MatterChecklist {
  private readonly api = inject(ApiService);
  readonly matterId = input.required<string>();

  protected readonly runs = signal<Run[]>([]);
  protected readonly templates = signal<Template[]>([]);
  protected readonly chosen = signal<Template | null>(null);
  protected readonly opened = signal(false);
  protected readonly loaded = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);

  constructor() { queueMicrotask(() => this.loadRuns()); }

  private loadRuns(): void {
    this.api.get<Run[]>(`/matters/${this.matterId()}/checklists`).subscribe({ next: (r) => this.runs.set(r), error: () => this.runs.set([]) });
  }

  protected already(): boolean {
    const c = this.chosen();
    return !!c && this.runs().some((r) => r.templateId === c.id);
  }

  protected open(): void {
    this.opened.set(true);
    this.error.set(null);
    this.chosen.set(null);
    this.api.get<Template[]>('/checklists').subscribe({ next: (t) => { this.templates.set(t); this.loaded.set(true); }, error: (e) => this.error.set(errorMessage(e)) });
  }

  protected choose(id: string): void { this.chosen.set(this.templates().find((t) => t.id === id) ?? null); }

  protected apply(): void {
    const c = this.chosen();
    if (!c) return;
    this.busy.set(true);
    this.error.set(null);
    this.api.post<{ tasks: number }>(`/matters/${this.matterId()}/checklists`, { templateId: c.id, again: this.already() }).subscribe({
      next: (r) => { this.busy.set(false); this.opened.set(false); this.notice.set(`${r.tasks} tasks created from "${c.name}".`); this.loadRuns(); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

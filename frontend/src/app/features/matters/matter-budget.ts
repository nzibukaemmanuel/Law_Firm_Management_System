import { DecimalPipe } from '@angular/common';
import { Component, inject, input, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';

interface Budget { budget: number | null; invoiced: number; unbilled: number; used: number; percent: number; level: 'NONE' | 'OK' | 'WATCH' | 'OVER' }

/** The fee budget of a matter: what is invoiced plus billable work not yet invoiced, against the agreed amount. */
@Component({
  selector: 'lx-matter-budget',
  imports: [DecimalPipe],
  template: `
    <div class="lx-card mt-4" aria-label="Fee budget">
      <div class="flex flex-wrap items-center justify-between gap-2">
        <h2 class="text-lg font-semibold">Fee budget</h2>
        @if (canEdit() && !editing()) { <button class="lx-btn-ghost" type="button" (click)="edit()">{{ b()?.budget ? 'Change' : 'Set a budget' }}</button> }
      </div>
      @if (error()) { <p class="mt-2 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (editing()) {
        <form class="mt-3 flex flex-wrap items-end gap-2" (submit)="$event.preventDefault(); save()">
          <div><label class="lx-label" for="mb-amt">Budget (RWF)</label><input id="mb-amt" class="lx-input" inputmode="numeric" [value]="draft()" (input)="draft.set($any($event.target).value)" /></div>
          <button class="lx-btn-primary" type="submit">Save</button>
          @if (b()?.budget) { <button class="lx-btn-ghost" type="button" (click)="remove()">Remove budget</button> }
          <button class="lx-btn-ghost" type="button" (click)="editing.set(false)">Cancel</button>
        </form>
      }
      @if (b(); as s) {
        @if (s.budget) {
          <p class="mt-3 text-sm">RWF {{ s.used | number }} of RWF {{ s.budget | number }} used ({{ s.percent }}%)
            @if (s.level === 'OVER') { <span class="lx-badge-bad ml-1">Over budget</span> } @else if (s.level === 'WATCH') { <span class="lx-badge-warn ml-1">Nearly used</span> }</p>
          <div class="mt-2 h-2 w-full overflow-hidden rounded-full bg-soft" role="progressbar" [attr.aria-valuenow]="s.percent > 100 ? 100 : s.percent" aria-valuemin="0" aria-valuemax="100">
            <div class="h-full" [class]="s.level === 'OVER' ? 'bg-danger' : s.level === 'WATCH' ? 'bg-gold' : 'bg-slate-brand'" [style.width.%]="s.percent > 100 ? 100 : s.percent"></div>
          </div>
          <p class="mt-2 text-xs text-navy/60">Invoiced RWF {{ s.invoiced | number }} + work not yet invoiced RWF {{ s.unbilled | number }}</p>
        } @else if (!editing()) { <p class="mt-2 text-sm text-navy/70">No budget set. Set one to be told when the work reaches 80% and 100% of it.</p> }
      }
    </div>
  `,
})
export class MatterBudget {
  private readonly api = inject(ApiService);
  readonly matterId = input.required<string>();
  readonly canEdit = input(false);

  protected readonly b = signal<Budget | null>(null);
  protected readonly editing = signal(false);
  protected readonly draft = signal('');
  protected readonly error = signal<string | null>(null);
  private loaded = false;

  constructor() {
    queueMicrotask(() => this.load());
  }

  private load(): void {
    if (this.loaded) return;
    this.loaded = true;
    this.api.get<Budget>(`/matters/${this.matterId()}/budget`).subscribe({ next: (x) => this.b.set(x), error: () => this.b.set(null) });
  }

  protected edit(): void { this.draft.set(this.b()?.budget ? String(this.b()!.budget) : ''); this.error.set(null); this.editing.set(true); }

  protected save(): void {
    const n = Number(this.draft().replace(/[\s,]/g, ''));
    if (!Number.isInteger(n) || n <= 0) { this.error.set('Enter the budget as a whole number of francs, more than zero.'); return; }
    this.send(n);
  }

  protected remove(): void { this.send(null); }

  private send(amount: number | null): void {
    this.error.set(null);
    this.api.put<Budget>(`/matters/${this.matterId()}/budget`, { amount }).subscribe({
      next: (x) => { this.b.set(x); this.editing.set(false); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }
}

import { DatePipe } from '@angular/common';
import { Component, inject, input, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';

interface Update { id: string; title: string; body: string | null; createdAt: string; author: string | null; retracted: boolean }

/** What the client is told about this matter. Nothing here comes from the internal timeline or notes. */
@Component({
  selector: 'lx-client-updates-panel',
  imports: [ReactiveFormsModule, DatePipe],
  template: `
    <div class="lx-card">
      <p class="text-sm text-navy/70">The client reads these in their portal. Write in plain words. Do not put privileged advice or other people's details here: nothing from the internal timeline is shared unless you write it here.</p>
      @if (error()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (canWrite()) {
        <form [formGroup]="form" (ngSubmit)="publish()" class="mt-3 space-y-2 border-b border-navy/10 pb-4" novalidate>
          <input class="lx-input" formControlName="title" maxlength="150" placeholder="For example: Court date set" aria-label="Update title" />
          <textarea class="lx-input" rows="2" formControlName="body" maxlength="1000" placeholder="A sentence or two the client will understand" aria-label="Update details"></textarea>
          <button class="lx-btn-primary" type="submit" [disabled]="busy()">Share with the client</button>
        </form>
      }
      <ul class="mt-3 space-y-3 text-sm">
        @for (u of items(); track u.id) {
          <li class="border-l-2 pl-3" [class]="u.retracted ? 'border-navy/10 opacity-60' : 'border-gold'">
            <p class="font-medium">{{ u.title }} @if (u.retracted) { <span class="lx-badge-neutral">Taken back</span> }</p>
            @if (u.body) { <p class="whitespace-pre-line text-navy/80">{{ u.body }}</p> }
            <p class="text-xs text-navy/70">{{ u.author || 'Staff' }} - {{ u.createdAt | date: 'medium' }}
              @if (!u.retracted && canWrite()) { - <button type="button" class="underline" (click)="retract(u)">Take back</button> }</p>
          </li>
        } @empty { <li class="text-navy/70">The client has not been told anything yet.</li> }
      </ul>
    </div>
  `,
})
export class ClientUpdatesPanel {
  readonly matterId = input.required<string>();
  readonly canWrite = input(false);
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly items = signal<Update[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly form = this.fb.group({ title: ['', [Validators.required, Validators.maxLength(150)]], body: [''] });

  constructor() { queueMicrotask(() => this.load()); }

  private load(): void {
    this.api.get<Update[]>(`/matters/${this.matterId()}/client-updates`).subscribe({ next: (r) => this.items.set(r), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected publish(): void {
    if (this.form.invalid) { this.error.set('Write a short title for the update.'); return; }
    const v = this.form.getRawValue();
    this.busy.set(true);
    this.error.set(null);
    this.api.post<Update>(`/matters/${this.matterId()}/client-updates`, { title: v.title.trim(), body: v.body.trim() || null }).subscribe({
      next: () => { this.busy.set(false); this.form.reset({ title: '', body: '' }); this.load(); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected retract(u: Update): void {
    this.api.post(`/matters/${this.matterId()}/client-updates/${u.id}/retract`, {}).subscribe({ next: () => this.load(), error: (e) => this.error.set(errorMessage(e)) });
  }
}

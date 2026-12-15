import { Component, computed, inject, input, output, signal } from '@angular/core';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { Modal } from '../../core/ui/modal';

export type DeleteOutcome = 'DELETED' | 'SENT_FOR_APPROVAL';

/** Permanently deletes an archived client: needs a reason and the typed reference, and may wait for a second person's approval. */
@Component({
  selector: 'lx-client-delete-dialog',
  imports: [Modal, ReactiveFormsModule],
  template: `
    <lx-modal heading="Delete this client permanently?" (closed)="closed.emit()">
      <p class="text-sm"><strong>{{ client().displayName }}</strong> ({{ client().reference }}) will be erased, with its contacts and folders. This cannot be undone.</p>
      <p class="mt-2 text-sm text-navy/70">Only an archived client with no matters, invoices, documents or other records can be deleted. A second administrator may need to approve the request.</p>
      @if (error()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      <label class="lx-label mt-4" for="del-reason">Reason</label>
      <textarea id="del-reason" class="lx-input" rows="3" maxlength="500" [formControl]="reason"></textarea>
      <label class="lx-label mt-3" for="del-ref">Type {{ client().reference }} to confirm</label>
      <input id="del-ref" class="lx-input" autocomplete="off" [formControl]="typed" />
      <div class="mt-5 flex justify-end gap-2">
        <button class="lx-btn-ghost" type="button" (click)="closed.emit()">Cancel</button>
        <button class="lx-btn-primary" type="button" [disabled]="!ready() || busy()" (click)="submit()">Delete permanently</button>
      </div>
    </lx-modal>
  `,
})
export class ClientDeleteDialog {
  readonly client = input.required<{ id: string; reference: string; displayName: string }>();
  readonly closed = output<void>();
  readonly done = output<DeleteOutcome>();
  private readonly api = inject(ApiService);
  protected readonly reason = new FormControl('', { nonNullable: true });
  protected readonly typed = new FormControl('', { nonNullable: true });
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  private readonly tick = signal(0);

  constructor() {
    this.reason.valueChanges.subscribe(() => this.tick.update((n) => n + 1));
    this.typed.valueChanges.subscribe(() => this.tick.update((n) => n + 1));
  }

  protected readonly ready = computed(() => {
    this.tick();
    return this.reason.value.trim().length > 0 && this.typed.value.trim() === this.client().reference;
  });

  protected submit(): void {
    if (!this.ready()) return;
    this.busy.set(true);
    this.error.set(null);
    this.api.post<{ deleted: boolean }>(`/clients/${this.client().id}/delete`, { reason: this.reason.value.trim() }).subscribe({
      next: (r) => { this.busy.set(false); this.done.emit(r?.deleted ? 'DELETED' : 'SENT_FOR_APPROVAL'); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

import { DatePipe } from '@angular/common';
import { Component, inject, output, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';

export interface ContactDetails { phone: string | null; email: string | null; address: string | null; city: string | null }
export interface ContactChange {
  id: string; clientId: string; clientName: string; current: ContactDetails; proposed: ContactDetails;
  changes: string[]; status: string; reviewNote: string | null; createdAt: string;
}

/** Staff queue: new contact details clients have sent. Accepting updates the client record; rejecting needs a reason. */
@Component({
  selector: 'lx-contact-changes',
  imports: [DatePipe],
  template: `
    @if (error()) { <p class="mb-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
    <ul class="space-y-3">
      @for (c of items(); track c.id) {
        <li class="lx-card">
          <p class="font-medium text-navy">{{ c.clientName }} <span class="text-sm font-normal text-navy/70">sent {{ c.createdAt | date: 'medium' }}</span></p>
          <dl class="mt-2 grid gap-1 text-sm sm:grid-cols-[8rem_1fr_1fr]">
            <dt class="font-medium"></dt><dd class="font-medium text-navy/70">Now</dd><dd class="font-medium text-navy/70">Asked for</dd>
            @for (f of fields; track f[0]) {
              @if (c.changes.includes(f[0])) {
                <dt>{{ f[1] }}</dt><dd>{{ value(c.current, f[0]) }}</dd><dd class="font-medium">{{ value(c.proposed, f[0]) }}</dd>
              }
            }
          </dl>
          @if (rejecting() === c.id) {
            <div class="mt-3 flex flex-wrap gap-2">
              <label class="sr-only" [for]="'cc-r-' + c.id">Reason the client will see</label>
              <input [id]="'cc-r-' + c.id" #reason class="lx-input flex-1" maxlength="500" placeholder="Reason the client will see" />
              <button class="lx-btn-ghost" type="button" (click)="rejecting.set(null)">Cancel</button>
              <button class="lx-btn-primary" type="button" (click)="reject(c, reason.value)">Reject</button>
            </div>
          } @else {
            <div class="mt-3 flex gap-2"><button class="lx-btn-ghost" type="button" (click)="rejecting.set(c.id)">Reject</button><button class="lx-btn-primary" type="button" (click)="accept(c)">Accept and update the client</button></div>
          }
        </li>
      } @empty { <li class="lx-card text-center text-navy/70">No contact changes are waiting.</li> }
    </ul>
  `,
})
export class ContactChanges {
  private readonly api = inject(ApiService);
  readonly counted = output<number>();
  protected readonly fields: [keyof ContactDetails, string][] = [['phone', 'Phone'], ['email', 'Email'], ['address', 'Address'], ['city', 'City']];
  protected readonly items = signal<ContactChange[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly rejecting = signal<string | null>(null);

  constructor() { this.load(); }

  protected value(d: ContactDetails, k: string): string { return (d as unknown as Record<string, string | null>)[k] || '(empty)'; }

  private load(): void {
    this.api.get<ContactChange[]>('/portal-requests/contact-changes').subscribe({
      next: (r) => { this.items.set(r); this.counted.emit(r.length); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected accept(c: ContactChange): void {
    this.error.set(null);
    this.api.post(`/portal-requests/contact-changes/${c.id}/accept`, {}).subscribe({ next: () => this.load(), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected reject(c: ContactChange, reason: string): void {
    if (!reason.trim()) { this.error.set('Give the client a reason.'); return; }
    this.error.set(null);
    this.api.post(`/portal-requests/contact-changes/${c.id}/reject`, { reason }).subscribe({
      next: () => { this.rejecting.set(null); this.load(); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }
}

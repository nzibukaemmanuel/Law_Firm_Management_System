import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';

interface Slot { id: string; startsAt: string; endsAt: string; location: string | null; status: 'OPEN' | 'BOOKED'; owner: string; clientName: string | null }

/** Times staff offer to clients. A client who picks one gets the appointment at once. */
@Component({
  selector: 'lx-appointment-slots',
  imports: [ReactiveFormsModule, DatePipe],
  template: `
    <div class="lx-card">
      <h2 class="text-lg font-semibold text-navy">Offer open times</h2>
      <p class="mt-1 text-sm text-navy/70">Pick a day and the hours you are free. Clients choose a time and it goes straight onto your calendar. Times are Kigali time.</p>
      @if (error()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      <form [formGroup]="form" (ngSubmit)="publish()" class="mt-3 grid gap-3 sm:grid-cols-5" novalidate>
        <div><label class="lx-label" for="sl-d">Day</label><input id="sl-d" type="date" class="lx-input" formControlName="date" /></div>
        <div><label class="lx-label" for="sl-f">From</label><input id="sl-f" type="time" class="lx-input" formControlName="from" /></div>
        <div><label class="lx-label" for="sl-t">Until</label><input id="sl-t" type="time" class="lx-input" formControlName="to" /></div>
        <div><label class="lx-label" for="sl-m">Each visit</label><select id="sl-m" class="lx-input" formControlName="minutes">
          <option value="15">15 minutes</option><option value="30">30 minutes</option><option value="45">45 minutes</option><option value="60">1 hour</option><option value="90">90 minutes</option></select></div>
        <div><label class="lx-label" for="sl-l">Where</label><input id="sl-l" class="lx-input" formControlName="location" maxlength="250" placeholder="Office or video call" /></div>
        <div class="sm:col-span-5"><button class="lx-btn-primary" type="submit" [disabled]="busy()">Offer these times</button></div>
      </form>
    </div>
    <ul class="mt-4 space-y-2">
      @for (s of items(); track s.id) {
        <li class="lx-card flex flex-wrap items-center justify-between gap-2 text-sm">
          <span><span class="font-medium">{{ s.startsAt | date: 'EEE d MMM, HH:mm' }} - {{ s.endsAt | date: 'HH:mm' }}</span>
            <span class="block text-xs text-navy/70">{{ s.owner }}@if (s.location) { - {{ s.location }} }@if (s.clientName) { - booked by {{ s.clientName }} }</span></span>
          <span class="flex items-center gap-2"><span [class]="s.status === 'BOOKED' ? 'lx-badge-ok' : 'lx-badge-neutral'">{{ s.status === 'BOOKED' ? 'Booked' : 'Open' }}</span>
            <button type="button" class="text-xs underline" (click)="cancel(s)">Cancel</button></span>
          @if (cancelling()?.id === s.id) {
            <form class="flex w-full gap-2" (ngSubmit)="confirmCancel(s)">
              <input class="lx-input flex-1" [value]="reason()" (input)="reason.set($any($event.target).value)" maxlength="500" placeholder="Why? The client will be told" [attr.aria-label]="'Reason for cancelling'" />
              <button class="lx-btn-primary" type="submit">Cancel this time</button>
            </form>
          }
        </li>
      } @empty { <li class="lx-card text-center text-navy/70">You have not offered any times.</li> }
    </ul>
  `,
})
export class AppointmentSlots {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly items = signal<Slot[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly cancelling = signal<Slot | null>(null);
  protected readonly reason = signal('');
  protected readonly form = this.fb.group({
    date: ['', Validators.required], from: ['09:00', Validators.required], to: ['12:00', Validators.required], minutes: ['30'], location: [''],
  });

  constructor() { queueMicrotask(() => this.load()); }

  private load(): void {
    this.api.get<Slot[]>('/portal-requests/slots').subscribe({ next: (r) => this.items.set(r), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected publish(): void {
    if (this.form.invalid) { this.error.set('Choose a day and the hours you are free.'); return; }
    const v = this.form.getRawValue();
    this.busy.set(true);
    this.error.set(null);
    this.api.post<Slot[]>('/portal-requests/slots', { date: v.date, from: v.from, to: v.to, minutes: Number(v.minutes), location: v.location.trim() || null }).subscribe({
      next: () => { this.busy.set(false); this.load(); }, error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected cancel(s: Slot): void {
    if (s.status === 'BOOKED') { this.reason.set(''); this.cancelling.set(s); return; }
    this.send(s, null);
  }

  protected confirmCancel(s: Slot): void {
    if (!this.reason().trim()) { this.error.set('Give a reason so the client can be told.'); return; }
    this.send(s, this.reason().trim());
  }

  private send(s: Slot, reason: string | null): void {
    this.api.post(`/portal-requests/slots/${s.id}/cancel`, { reason }).subscribe({
      next: () => { this.cancelling.set(null); this.error.set(null); this.load(); }, error: (e) => this.error.set(errorMessage(e)),
    });
  }
}

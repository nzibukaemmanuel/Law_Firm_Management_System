import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { Preferences } from '@capacitor/preferences';
import { IonButton, IonCheckbox, IonContent, IonDatetime, IonHeader, IonInput, IonItem, IonLabel, IonList, IonListHeader, IonNote, IonSearchbar, IonSpinner, IonTextarea, IonTitle, IonToolbar } from '@ionic/angular';
import { ApiService, errorMessage } from '../../core/api.service';
import { MatterSummary, PageResponse, TimeEntry, rwf } from '../../core/models';
import { buildTimeEntry } from './time.util';

const RATE_KEY = 'lexora_last_hourly_rate';

/** Log time against a matter from a phone. The hourly rate is remembered on the device (it is not a secret). */
@Component({
  selector: 'app-time',
  imports: [DatePipe, IonHeader, IonToolbar, IonTitle, IonContent, IonList, IonListHeader, IonItem, IonLabel, IonNote, IonInput, IonTextarea, IonCheckbox, IonButton, IonSearchbar, IonDatetime, IonSpinner],
  template: `
    <ion-header><ion-toolbar><ion-title>Log time</ion-title></ion-toolbar></ion-header>
    <ion-content class="ion-padding">
      @if (message()) { <p class="error" role="alert">{{ message() }}</p> }
      @if (saved()) { <p style="padding: 0.75rem; border-radius: 0.5rem; background: rgba(31,122,77,0.1); color: #1f7a4d;" role="status">{{ saved() }}</p> }

      @if (matter(); as m) {
        <ion-item lines="none"><ion-label class="ion-text-wrap"><h2>{{ m.reference }}</h2><p>{{ m.title }}</p></ion-label><ion-button slot="end" fill="clear" (click)="matter.set(null)">Change</ion-button></ion-item>
      } @else {
        <ion-searchbar placeholder="Find a matter" debounce="400" (ionInput)="find($any($event).detail.value)" />
        <ion-list>
          @for (m of results(); track m.id) {
            <ion-item button (click)="choose(m)"><ion-label class="ion-text-wrap"><h2>{{ m.title }}</h2><p>{{ m.reference }} - {{ m.clientName }}</p></ion-label></ion-item>
          }
        </ion-list>
      }

      <ion-datetime presentation="date" [value]="date()" (ionChange)="date.set($any($event).detail.value)" [max]="today" />
      <ion-list lines="full">
        <ion-item><ion-input label="Hours" labelPlacement="floating" inputmode="decimal" [value]="hours()" (ionInput)="hours.set($any($event).detail.value ?? '')" /></ion-item>
        <ion-item><ion-input label="Hourly rate (RWF)" labelPlacement="floating" inputmode="numeric" [value]="rate()" (ionInput)="rate.set($any($event).detail.value ?? '')" /></ion-item>
        <ion-item><ion-textarea label="What did you do?" labelPlacement="floating" rows="3" maxlength="500" [value]="description()" (ionInput)="description.set($any($event).detail.value ?? '')" /></ion-item>
        <ion-item><ion-checkbox [checked]="billable()" (ionChange)="billable.set($any($event).detail.checked)">Billable</ion-checkbox></ion-item>
      </ion-list>
      <ion-button expand="block" style="margin-top: 1rem;" [disabled]="busy()" (click)="save()">@if (busy()) { <ion-spinner name="dots" /> } @else { Save time }</ion-button>

      <ion-list>
        <ion-list-header><ion-label>Recent entries</ion-label></ion-list-header>
        @for (t of recent(); track t.id) {
          <ion-item><ion-label class="ion-text-wrap"><h3>{{ t.description }}</h3><p>{{ t.matterReference }} - {{ t.workDate | date: 'mediumDate' }} - {{ t.hours }} h</p></ion-label><ion-note slot="end">{{ rwf(t.amount) }}</ion-note></ion-item>
        } @empty { <ion-item><ion-label>No entries yet.</ion-label></ion-item> }
      </ion-list>
    </ion-content>
  `,
})
export class TimePage {
  private readonly api = inject(ApiService);
  protected readonly rwf = rwf;
  protected readonly today = new Date().toISOString().slice(0, 10);
  protected readonly matter = signal<MatterSummary | null>(null);
  protected readonly results = signal<MatterSummary[]>([]);
  protected readonly recent = signal<TimeEntry[]>([]);
  protected readonly date = signal(this.today);
  protected readonly hours = signal('');
  protected readonly rate = signal('');
  protected readonly description = signal('');
  protected readonly billable = signal(true);
  protected readonly busy = signal(false);
  protected readonly message = signal<string | null>(null);
  protected readonly saved = signal<string | null>(null);

  constructor() {
    Preferences.get({ key: RATE_KEY }).then((r) => { if (r.value && !this.rate()) this.rate.set(r.value); }).catch(() => undefined);
    this.loadRecent();
  }

  private loadRecent(): void {
    this.api.get<TimeEntry[]>('/billing/time-entries').subscribe({ next: (t) => this.recent.set(t.slice(0, 10)), error: () => this.recent.set([]) });
  }

  protected find(q: string | null | undefined): void {
    const term = (q ?? '').trim();
    if (term.length < 2) { this.results.set([]); return; }
    this.api.get<PageResponse<MatterSummary>>('/matters', { q: term, size: 10 }).subscribe({ next: (p) => this.results.set(p.items), error: (e) => this.message.set(errorMessage(e)) });
  }

  protected choose(m: MatterSummary): void { this.matter.set(m); this.results.set([]); }

  protected save(): void {
    this.message.set(null);
    this.saved.set(null);
    const r = buildTimeEntry({ matterId: this.matter()?.id ?? '', workDate: this.date(), hours: this.hours(), hourlyRate: this.rate(), billable: this.billable(), description: this.description() });
    if (!r.ok) { this.message.set(r.message); return; }
    this.busy.set(true);
    this.api.post<TimeEntry>('/billing/time-entries', r.payload).subscribe({
      next: () => {
        this.busy.set(false);
        Preferences.set({ key: RATE_KEY, value: String(r.payload.hourlyRate) }).catch(() => undefined);
        this.saved.set('Time saved.');
        this.hours.set('');
        this.description.set('');
        this.loadRecent();
      },
      error: (e) => { this.busy.set(false); this.message.set(errorMessage(e)); },
    });
  }
}

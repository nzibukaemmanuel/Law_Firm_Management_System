import { Component, inject, signal } from '@angular/core';
import { IonContent, IonHeader, IonItem, IonItemDivider, IonLabel, IonList, IonNote, IonRefresher, IonRefresherContent, IonTitle, IonToolbar } from '@ionic/angular';
import { ApiService, errorMessage } from '../../core/api.service';
import { CalendarEvent, pretty } from '../../core/models';
import { DayGroup, groupByDay, nextTwoWeeks } from './calendar.util';

@Component({
  selector: 'app-calendar',
  imports: [IonHeader, IonToolbar, IonTitle, IonContent, IonList, IonItemDivider, IonItem, IonLabel, IonNote, IonRefresher, IonRefresherContent],
  template: `
    <ion-header><ion-toolbar><ion-title>Calendar</ion-title></ion-toolbar></ion-header>
    <ion-content>
      <ion-refresher slot="fixed" (ionRefresh)="reload($event)"><ion-refresher-content /></ion-refresher>
      @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
      @for (g of groups(); track g.key) {
        <ion-list>
          <ion-item-divider color="light"><ion-label>{{ g.label }}</ion-label></ion-item-divider>
          @for (e of g.events; track e.id) {
            <ion-item (click)="toggle(e.id)" button detail="false">
              <ion-label class="ion-text-wrap">
                <h2>{{ e.title }}</h2>
                <p>{{ time(e.startsAt) }}@if (e.endsAt) { - {{ time(e.endsAt) }} } - {{ pretty(e.eventType) }}@if (e.matterReference) { - {{ e.matterReference }} }</p>
                @if (e.location || e.court) { <p>{{ e.court || e.location }}</p> }
                @if (open() === e.id) {
                  @if (e.description) { <p>{{ e.description }}</p> }
                  @if (e.attendees.length) { <p>With: {{ names(e) }}</p> }
                }
              </ion-label>
              <ion-note slot="end">{{ pretty(e.status) }}</ion-note>
            </ion-item>
          }
        </ion-list>
      } @empty {
        @if (!error() && loaded()) { <p class="empty">Nothing in your calendar for the next two weeks.</p> }
      }
    </ion-content>
  `,
})
export class CalendarPage {
  private readonly api = inject(ApiService);
  protected readonly pretty = pretty;
  protected readonly groups = signal<DayGroup[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly loaded = signal(false);
  protected readonly open = signal<string | null>(null);

  constructor() { this.load(); }

  protected load(done?: () => void): void {
    this.api.get<CalendarEvent[]>('/calendar/events', nextTwoWeeks()).subscribe({
      next: (events) => { this.groups.set(groupByDay(events)); this.error.set(null); this.loaded.set(true); done?.(); },
      error: (e) => { this.error.set(errorMessage(e)); this.loaded.set(true); done?.(); },
    });
  }

  protected reload(ev: Event): void { this.load(() => (ev as CustomEvent).detail.complete()); }
  protected toggle(id: string): void { this.open.set(this.open() === id ? null : id); }
  protected names(e: CalendarEvent): string { return e.attendees.map((a) => a.name).join(', '); }
  protected time(iso: string): string { return new Date(iso).toLocaleTimeString([], { hour: '2-digit', minute: '2-digit' }); }
}

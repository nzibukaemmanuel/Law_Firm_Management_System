import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { IonBadge, IonButton, IonContent, IonHeader, IonItem, IonLabel, IonList, IonRefresher, IonRefresherContent, IonSegment, IonSegmentButton, IonTitle, IonToolbar } from '@ionic/angular';
import { ApiService, errorMessage } from '../../core/api.service';
import { TaskItem, pretty } from '../../core/models';
import { TaskFilter, counts, filterTasks } from './tasks.util';

@Component({
  selector: 'app-tasks',
  imports: [DatePipe, IonHeader, IonToolbar, IonTitle, IonContent, IonSegment, IonSegmentButton, IonLabel, IonList, IonItem, IonBadge, IonButton, IonRefresher, IonRefresherContent],
  template: `
    <ion-header>
      <ion-toolbar><ion-title>My tasks</ion-title></ion-toolbar>
      <ion-toolbar>
        <ion-segment [value]="filter()" (ionChange)="filter.set($any($event).detail.value)">
          <ion-segment-button value="open"><ion-label>Open ({{ count().open }})</ion-label></ion-segment-button>
          <ion-segment-button value="overdue"><ion-label>Overdue ({{ count().overdue }})</ion-label></ion-segment-button>
          <ion-segment-button value="done"><ion-label>Done</ion-label></ion-segment-button>
        </ion-segment>
      </ion-toolbar>
    </ion-header>
    <ion-content>
      <ion-refresher slot="fixed" (ionRefresh)="reload($event)"><ion-refresher-content /></ion-refresher>
      @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
      <ion-list>
        @for (t of shown(); track t.id) {
          <ion-item>
            <ion-label class="ion-text-wrap">
              <h2>{{ t.title }}</h2>
              <p>@if (t.dueDate) { Due {{ t.dueDate | date: 'mediumDate' }} - } {{ pretty(t.priority) }}@if (t.matterReference) { - {{ t.matterReference }} }</p>
            </ion-label>
            @if (t.overdue && t.status !== 'DONE') { <ion-badge color="danger" slot="end">Overdue</ion-badge> }
            @if (t.canChangeStatus && t.status !== 'DONE') { <ion-button slot="end" size="small" fill="outline" [disabled]="busy() === t.id" (click)="complete(t)">Done</ion-button> }
          </ion-item>
        }
      </ion-list>
      @if (!shown().length && !error() && loaded()) { <p class="empty">Nothing here.</p> }
    </ion-content>
  `,
})
export class TasksPage {
  private readonly api = inject(ApiService);
  protected readonly pretty = pretty;
  protected readonly tasks = signal<TaskItem[]>([]);
  protected readonly filter = signal<TaskFilter>('open');
  protected readonly error = signal<string | null>(null);
  protected readonly loaded = signal(false);
  protected readonly busy = signal<string | null>(null);
  protected readonly shown = computed(() => filterTasks(this.tasks(), this.filter()));
  protected readonly count = computed(() => counts(this.tasks()));

  constructor() { this.load(); }

  protected load(done?: () => void): void {
    this.api.get<TaskItem[]>('/tasks', { scope: 'mine' }).subscribe({
      next: (t) => { this.tasks.set(t); this.error.set(null); this.loaded.set(true); done?.(); },
      error: (e) => { this.error.set(errorMessage(e)); this.loaded.set(true); done?.(); },
    });
  }

  protected reload(ev: Event): void { this.load(() => (ev as CustomEvent).detail.complete()); }

  protected complete(t: TaskItem): void {
    this.busy.set(t.id);
    this.api.post<TaskItem>(`/tasks/${t.id}/status`, { status: 'DONE' }).subscribe({
      next: (u) => { this.tasks.update((all) => all.map((x) => (x.id === t.id ? { ...x, ...u } : x))); this.busy.set(null); },
      error: (e) => { this.error.set(errorMessage(e)); this.busy.set(null); },
    });
  }
}

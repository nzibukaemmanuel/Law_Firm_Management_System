import { DatePipe } from '@angular/common';
import { Component, inject, input, signal } from '@angular/core';
import { IonBackButton, IonButtons, IonContent, IonHeader, IonItem, IonLabel, IonList, IonListHeader, IonTitle, IonToolbar } from '@ionic/angular';
import { ApiService, errorMessage } from '../../core/api.service';
import { MatterDetail, pretty } from '../../core/models';

/** A read-only summary. Privileged notes and the internal timeline stay in the web app. */
@Component({
  selector: 'app-matter-detail',
  imports: [DatePipe, IonHeader, IonToolbar, IonButtons, IonBackButton, IonTitle, IonContent, IonList, IonListHeader, IonItem, IonLabel],
  template: `
    <ion-header>
      <ion-toolbar>
        <ion-buttons slot="start"><ion-back-button defaultHref="/tabs/matters" /></ion-buttons>
        <ion-title>{{ matter()?.reference || 'Matter' }}</ion-title>
      </ion-toolbar>
    </ion-header>
    <ion-content>
      @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
      @if (matter(); as m) {
        <ion-list>
          <ion-item><ion-label class="ion-text-wrap"><h1>{{ m.title }}</h1><p>{{ pretty(m.status) }} - {{ pretty(m.priority) }} priority</p></ion-label></ion-item>
          <ion-item><ion-label>Client<p>{{ m.clientName }}{{ m.clientReference ? ' (' + m.clientReference + ')' : '' }}</p></ion-label></ion-item>
          <ion-item><ion-label>Opened<p>{{ m.openedOn | date: 'mediumDate' }}</p></ion-label></ion-item>
          @if (m.court) { <ion-item><ion-label>Court<p>{{ m.court }}{{ m.caseNumber ? ' - ' + m.caseNumber : '' }}</p></ion-label></ion-item> }
          @if (m.description) { <ion-item><ion-label class="ion-text-wrap">About<p>{{ m.description }}</p></ion-label></ion-item> }
          <ion-list-header><ion-label>Lawyers</ion-label></ion-list-header>
          @for (l of m.lawyers; track $index) { <ion-item><ion-label>{{ l.name }}<p>{{ pretty(l.role) }}</p></ion-label></ion-item> }
          <ion-list-header><ion-label>Parties</ion-label></ion-list-header>
          @for (p of m.parties; track p.id) { <ion-item><ion-label>{{ p.name }}<p>{{ pretty(p.type) }}</p></ion-label></ion-item> }
          @empty { <ion-item><ion-label>None recorded</ion-label></ion-item> }
        </ion-list>
      }
    </ion-content>
  `,
})
export class MatterDetailPage {
  private readonly api = inject(ApiService);
  /** From the route, via withComponentInputBinding(). */
  readonly id = input.required<string>();
  protected readonly pretty = pretty;
  protected readonly matter = signal<MatterDetail | null>(null);
  protected readonly error = signal<string | null>(null);

  constructor() {
    queueMicrotask(() => this.api.get<MatterDetail>(`/matters/${this.id()}`).subscribe({
      next: (m) => this.matter.set(m),
      error: (e) => this.error.set(errorMessage(e)),
    }));
  }
}

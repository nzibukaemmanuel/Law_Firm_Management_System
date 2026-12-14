import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { IonContent, IonHeader, IonItem, IonLabel, IonList, IonNote, IonSearchbar, IonTitle, IonToolbar } from '@ionic/angular';
import { ApiService, errorMessage } from '../../core/api.service';
import { MatterSummary, PageResponse, pretty } from '../../core/models';

@Component({
  selector: 'app-matters',
  imports: [RouterLink, IonHeader, IonToolbar, IonTitle, IonSearchbar, IonContent, IonList, IonItem, IonLabel, IonNote],
  template: `
    <ion-header>
      <ion-toolbar><ion-title>Matters</ion-title></ion-toolbar>
      <ion-toolbar><ion-searchbar placeholder="Reference, title or client" debounce="400" (ionInput)="search($any($event).detail.value)" /></ion-toolbar>
    </ion-header>
    <ion-content>
      @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
      <ion-list>
        @for (m of matters(); track m.id) {
          <ion-item [routerLink]="['/tabs/matters', m.id]" button detail>
            <ion-label class="ion-text-wrap">
              <h2>{{ m.title }}</h2>
              <p>{{ m.reference }} - {{ m.clientName }}</p>
            </ion-label>
            <ion-note slot="end">{{ pretty(m.status) }}</ion-note>
          </ion-item>
        }
      </ion-list>
      @if (!matters().length && !error() && loaded()) { <p class="empty">No matters found.</p> }
    </ion-content>
  `,
})
export class MattersPage {
  private readonly api = inject(ApiService);
  protected readonly pretty = pretty;
  protected readonly matters = signal<MatterSummary[]>([]);
  protected readonly error = signal<string | null>(null);
  protected readonly loaded = signal(false);

  constructor() { this.search(''); }

  protected search(q: string | null | undefined): void {
    this.api.get<PageResponse<MatterSummary>>('/matters', { q: (q ?? '').trim(), size: 30 }).subscribe({
      next: (p) => { this.matters.set(p.items); this.error.set(null); this.loaded.set(true); },
      error: (e) => { this.error.set(errorMessage(e)); this.loaded.set(true); },
    });
  }
}

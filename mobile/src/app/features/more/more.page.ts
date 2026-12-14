import { DatePipe } from '@angular/common';
import { Component, inject, signal } from '@angular/core';
import { Router } from '@angular/router';
import { IonButton, IonContent, IonHeader, IonItem, IonLabel, IonList, IonListHeader, IonNote, IonTitle, IonToolbar } from '@ionic/angular';
import { ApiService, errorMessage } from '../../core/api.service';
import { AuthService } from '../../core/auth.service';
import { API_BASE } from '../../core/config';
import { Inbox, NotificationItem, pretty } from '../../core/models';

@Component({
  selector: 'app-more',
  imports: [DatePipe, IonHeader, IonToolbar, IonTitle, IonContent, IonList, IonListHeader, IonItem, IonLabel, IonNote, IonButton],
  template: `
    <ion-header><ion-toolbar><ion-title>More</ion-title></ion-toolbar></ion-header>
    <ion-content>
      @if (auth.user(); as u) {
        <ion-list>
          <ion-item><ion-label>{{ u.fullName }}<p>{{ u.email }}</p><p>{{ roles() }}</p></ion-label></ion-item>
          <ion-item><ion-label>Server<p>{{ server }}</p></ion-label></ion-item>
        </ion-list>
      }
      @if (error()) { <p class="error" role="alert">{{ error() }}</p> }
      <ion-list>
        <ion-list-header><ion-label>Notifications</ion-label></ion-list-header>
        @for (n of items(); track n.id) {
          <ion-item><ion-label class="ion-text-wrap" [style.font-weight]="n.read ? 'normal' : '600'">{{ n.title }}<p>{{ n.createdAt | date: 'medium' }}</p></ion-label></ion-item>
        } @empty { <ion-item><ion-label>No notifications.</ion-label></ion-item> }
      </ion-list>
      <div class="ion-padding"><ion-button expand="block" color="medium" fill="outline" (click)="signOut()">Sign out</ion-button></div>
      <ion-note class="ion-padding" style="display: block; text-align: center;">Notes and privileged material stay in the web app.</ion-note>
    </ion-content>
  `,
})
export class MorePage {
  protected readonly auth = inject(AuthService);
  private readonly api = inject(ApiService);
  private readonly router = inject(Router);
  protected readonly server = API_BASE.replace(/^https?:\/\//, '').replace(/\/api\/v1$/, '');
  protected readonly items = signal<NotificationItem[]>([]);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.api.get<Inbox>('/notifications').subscribe({ next: (i) => this.items.set(i.items.slice(0, 20)), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected roles(): string { return (this.auth.user()?.roles ?? []).map(pretty).join(', '); }

  protected signOut(): void {
    this.auth.signOut().subscribe(() => this.router.navigate(['/login']));
  }
}

import { Component, inject } from '@angular/core';
import { IonIcon, IonLabel, IonTabBar, IonTabButton, IonTabs } from '@ionic/angular';
import { addIcons } from 'ionicons';
import { calendarOutline, checkmarkDoneOutline, ellipsisHorizontalOutline, folderOpenOutline, timeOutline } from 'ionicons/icons';
import { AuthService } from '../../core/auth.service';

@Component({
  selector: 'app-tabs',
  imports: [IonTabs, IonTabBar, IonTabButton, IonIcon, IonLabel],
  template: `
    <ion-tabs>
      <ion-tab-bar slot="bottom">
        @if (auth.hasAny(['CALENDAR_READ'])) { <ion-tab-button tab="calendar"><ion-icon name="calendar-outline" /><ion-label>Calendar</ion-label></ion-tab-button> }
        @if (auth.hasAny(['TASK_READ'])) { <ion-tab-button tab="tasks"><ion-icon name="checkmark-done-outline" /><ion-label>Tasks</ion-label></ion-tab-button> }
        @if (auth.hasAny(['MATTER_READ', 'MATTER_READ_ALL'])) { <ion-tab-button tab="matters"><ion-icon name="folder-open-outline" /><ion-label>Matters</ion-label></ion-tab-button> }
        @if (auth.hasAny(['MATTER_WRITE'])) { <ion-tab-button tab="time"><ion-icon name="time-outline" /><ion-label>Time</ion-label></ion-tab-button> }
        <ion-tab-button tab="more"><ion-icon name="ellipsis-horizontal-outline" /><ion-label>More</ion-label></ion-tab-button>
      </ion-tab-bar>
    </ion-tabs>
  `,
})
export class TabsPage {
  protected readonly auth = inject(AuthService);
  constructor() {
    addIcons({ calendarOutline, checkmarkDoneOutline, folderOpenOutline, timeOutline, ellipsisHorizontalOutline });
  }
}

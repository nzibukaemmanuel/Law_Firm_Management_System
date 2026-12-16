import { Component, inject } from '@angular/core';
import { I18n, LANGS } from './i18n';

/** Small language chooser: English, Kinyarwanda, French. */
@Component({
  selector: 'lx-lang-switch',
  template: `
    <div class="flex items-center gap-1" role="group" aria-label="Language">
      @for (l of langs; track l.code) {
        <button type="button" [class]="i18n.lang() === l.code ? 'lx-btn-primary px-3 py-1 text-sm' : 'lx-btn-ghost px-3 py-1 text-sm'"
                [attr.aria-pressed]="i18n.lang() === l.code" [attr.lang]="l.code" (click)="i18n.set(l.code)">{{ l.label }}</button>
      }
    </div>
  `,
})
export class LangSwitch {
  protected readonly i18n = inject(I18n);
  protected readonly langs = LANGS;
}

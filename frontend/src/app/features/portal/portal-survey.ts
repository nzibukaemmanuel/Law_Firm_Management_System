import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';
import { I18n, TPipe } from '../../core/i18n/i18n';

interface Pending { matterId: string; reference: string; title: string }

/** After a matter closes: "How did we do?" A rating from 1 to 5 and an optional comment. Can be skipped. */
@Component({
  selector: 'lx-portal-survey',
  imports: [TPipe],
  template: `
    @if (current(); as p) {
      <section class="lx-card mt-4 border-l-4 border-gold" aria-labelledby="sv-h">
        <h2 id="sv-h" class="text-lg font-semibold">{{ 'How did we do?' | t }}</h2>
        <p class="text-sm text-navy/70">{{ 'Your matter "{title}" ({ref}) is closed. Two quick questions help us serve you better.' | t: { title: p.title, ref: p.reference } }}</p>
        @if (error()) { <p class="mt-2 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
        <fieldset class="mt-3"><legend class="lx-label">{{ 'How satisfied are you? (1 = not at all, 5 = very)' | t }}</legend>
          <div class="flex gap-2" role="radiogroup">
            @for (n of scale; track n) {
              <button type="button" role="radio" [attr.aria-checked]="rating() === n" [class]="rating() === n ? 'lx-btn-primary' : 'lx-btn-ghost'" (click)="rating.set(n)">{{ n }}</button>
            }
          </div></fieldset>
        <label class="lx-label mt-3" for="sv-c">{{ 'Anything we could do better? (optional)' | t }}</label>
        <textarea id="sv-c" #comment rows="2" maxlength="1000" class="lx-input"></textarea>
        <div class="mt-3 flex gap-2">
          <button type="button" class="lx-btn-ghost" [disabled]="busy()" (click)="skip(p)">{{ 'Not now' | t }}</button>
          <button type="button" class="lx-btn-primary" [disabled]="busy()" (click)="send(p, comment.value)">{{ 'Send' | t }}</button>
        </div>
      </section>
    }
  `,
})
export class PortalSurvey {
  private readonly api = inject(ApiService);
  protected readonly scale = [1, 2, 3, 4, 5];
  private readonly pending = signal<Pending[]>([]);
  protected readonly rating = signal(0);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);

  constructor() {
    this.api.get<Pending[]>('/portal/feedback/pending').subscribe({ next: (r) => this.pending.set(r), error: () => undefined });
  }

  protected current(): Pending | null { return this.pending()[0] ?? null; }

  protected send(p: Pending, comment: string): void {
    if (!this.rating()) { this.error.set('Choose a number from 1 to 5.'); return; }
    this.done(this.api.post(`/portal/matters/${p.matterId}/feedback`, { rating: this.rating(), comment: comment.trim() || null }), p);
  }

  protected skip(p: Pending): void { this.done(this.api.post(`/portal/matters/${p.matterId}/feedback/skip`, {}), p); }

  private done(call: ReturnType<ApiService['post']>, p: Pending): void {
    this.busy.set(true);
    this.error.set(null);
    call.subscribe({
      next: () => { this.busy.set(false); this.rating.set(0); this.pending.update((l) => l.filter((x) => x.matterId !== p.matterId)); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

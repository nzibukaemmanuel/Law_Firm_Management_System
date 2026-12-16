import { Component, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';
import { I18n, TPipe } from '../../core/i18n/i18n';

interface Groups { messages: boolean; documents: boolean; appointments: boolean; invoices: boolean }
interface SmsView { available: boolean; phone: string | null; confirmed: boolean; stopped: boolean; groups: Groups }
const GROUPS: [keyof Groups, string][] = [['messages', 'Messages'], ['documents', 'Documents and requests'], ['appointments', 'Appointments'], ['invoices', 'Invoices and payments']];

/** Text messages: the client proves the phone is theirs with a code, then chooses groups. Shown only when the firm has switched texts on. */
@Component({
  selector: 'lx-portal-sms',
  imports: [TPipe],
  template: `
    @if (view(); as v) {
      @if (v.available) {
        <div class="lx-card mt-4 max-w-xl">
          <h2 class="text-lg font-semibold">{{ 'Text messages' | t }}</h2>
          <p class="mt-1 text-sm text-navy/70">{{ 'We can text you that something is waiting. Texts never contain details and are sent between 07:00 and 20:00 only. Reply STOP to stop them.' | t }}</p>
          @if (error()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
          @if (notice()) { <p class="mt-3 rounded-lg bg-success/10 p-3 text-sm" role="status">{{ notice() }}</p> }
          @if (v.stopped) { <p class="mt-3 rounded-lg bg-gold/15 p-3 text-sm">{{ 'You asked us to stop texting you. Confirm your number again to turn texts back on.' | t }}</p> }

          @if (v.confirmed) {
            <p class="mt-3 text-sm">{{ 'Your number' | t }}: <strong>{{ v.phone }}</strong>
              <button type="button" class="ml-2 underline" (click)="remove()">{{ 'Remove' | t }}</button></p>
            <ul class="mt-2 divide-y divide-navy/5">
              @for (g of groups; track g[0]) {
                <li class="py-2"><label class="flex items-center gap-3 text-sm">
                  <input type="checkbox" [checked]="v.groups[g[0]]" (change)="toggle(g[0], $any($event.target).checked)" /> {{ g[1] | t }}</label></li>
              }
            </ul>
            <button type="button" class="lx-btn-primary mt-3" [disabled]="busy()" (click)="save()">{{ 'Save' | t }}</button>
          } @else if (codeSent()) {
            <div class="mt-3"><label class="lx-label" for="sms-c">{{ 'The 6-digit code we texted you' | t }}</label>
              <input id="sms-c" #code class="lx-input max-w-40 tracking-widest" inputmode="numeric" maxlength="6" autocomplete="one-time-code" />
              <div class="mt-2 flex gap-2"><button type="button" class="lx-btn-ghost" (click)="codeSent.set(false)">{{ 'Change number' | t }}</button>
                <button type="button" class="lx-btn-primary" [disabled]="busy()" (click)="confirm(code.value)">{{ 'Confirm' | t }}</button></div></div>
          } @else {
            <div class="mt-3"><label class="lx-label" for="sms-p">{{ 'Your mobile number' | t }}</label>
              <input id="sms-p" #phone class="lx-input max-w-xs" inputmode="tel" maxlength="20" placeholder="078 123 4567" autocomplete="tel" />
              <button type="button" class="lx-btn-primary mt-2" [disabled]="busy()" (click)="sendCode(phone.value)">{{ 'Text me a code' | t }}</button></div>
          }
        </div>
      }
    }
  `,
})
export class PortalSms {
  private readonly api = inject(ApiService);
  private readonly i18n = inject(I18n);
  protected readonly groups = GROUPS;
  protected readonly view = signal<SmsView | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly busy = signal(false);
  protected readonly codeSent = signal(false);

  constructor() { this.load(); }

  private load(): void {
    this.api.get<SmsView>('/portal/sms').subscribe({ next: (v) => this.view.set(v), error: (e) => this.error.set(errorMessage(e)) });
  }

  protected toggle(g: keyof Groups, on: boolean): void {
    this.notice.set(null);
    this.view.update((v) => (v ? { ...v, groups: { ...v.groups, [g]: on } } : v));
  }

  protected sendCode(phone: string): void {
    if (!phone.trim()) { this.error.set(this.i18n.t('Enter your mobile number.')); return; }
    this.run(this.api.post<void>('/portal/sms/phone', { phone }), () => this.codeSent.set(true));
  }

  protected confirm(code: string): void {
    if (!/^\d{6}$/.test(code.trim())) { this.error.set(this.i18n.t('Enter the 6-digit code.')); return; }
    this.run(this.api.post<void>('/portal/sms/phone/confirm', { code: code.trim() }), () => { this.codeSent.set(false); this.load(); });
  }

  protected save(): void {
    const v = this.view();
    if (!v) return;
    this.run(this.api.put<void>('/portal/sms/preferences', v.groups), () => this.notice.set(this.i18n.t('Saved.')));
  }

  protected remove(): void {
    this.run(this.api.delete<void>('/portal/sms/phone'), () => this.load());
  }

  private run(call: import('rxjs').Observable<unknown>, done: () => void): void {
    this.busy.set(true);
    this.error.set(null);
    this.notice.set(null);
    call.subscribe({ next: () => { this.busy.set(false); done(); }, error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); } });
  }
}

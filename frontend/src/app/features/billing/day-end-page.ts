import { DatePipe } from '@angular/common';
import { Component, computed, inject, signal } from '@angular/core';
import { ApiService, errorMessage } from '../../core/api.service';
import { pretty, rwf } from '../../core/legal-models';

interface Line { method: string; expected: number; payments: number; takenOut: number; counted: number | null; difference: number | null }
interface DayPayment { invoiceId: string; invoiceNumber: string; clientName: string; method: string; reference: string | null; amount: number; reversed: boolean; recordedBy: string }
interface Day {
  date: string; closed: boolean; closing: { closedBy: string; closedAt: string; notes: string | null } | null; lines: Line[]; payments: DayPayment[];
  expectedTotal: number; countedTotal: number | null; differenceTotal: number | null; canClose: boolean;
}
interface Recent { date: string; expected: number; counted: number; difference: number; closedBy: string }

const today = (): string => new Date().toLocaleDateString('en-CA', { timeZone: 'Africa/Kigali' });

/** End-of-day reconciliation: what the system says was received, against what is really held, by payment method. */
@Component({
  selector: 'lx-day-end',
  imports: [DatePipe],
  template: `
    <section class="mx-auto max-w-5xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">Day-end close</h1>
      <p class="text-navy/70">Count the money you hold for each payment method and compare it with what was recorded for the day. Amounts are in Rwandan francs. A closed day is never edited.</p>

      <div class="mt-6 flex flex-wrap items-end gap-3">
        <div><label class="lx-label" for="de-date">Day</label>
          <input id="de-date" type="date" class="lx-input" [value]="date()" [max]="max" (change)="pick($any($event.target).value)" /></div>
      </div>
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }

      @if (day(); as d) {
        @if (d.closed && d.closing) {
          <p class="mt-4 rounded-lg bg-navy/5 p-3 text-sm" role="status">Closed by <strong>{{ d.closing.closedBy }}</strong> on {{ d.closing.closedAt | date: 'medium' }}.
            @if (d.closing.notes) { <span class="block text-navy/70">Note: {{ d.closing.notes }}</span> }</p>
        }
        <div class="lx-card mt-4 overflow-x-auto p-0">
          <table class="lx-table">
            <thead><tr><th class="p-3">Method</th><th class="p-3 text-right">Recorded</th><th class="p-3 text-right">Counted</th><th class="p-3 text-right">Difference</th></tr></thead>
            <tbody>
              @for (l of d.lines; track l.method) {
                <tr class="border-t border-navy/10">
                  <td class="p-3">{{ pretty(l.method) }}<span class="block text-xs text-navy/70">{{ l.payments }} payment(s){{ l.takenOut ? ', ' + rwf(l.takenOut) + ' reversed' : '' }}</span></td>
                  <td class="p-3 text-right">{{ rwf(l.expected) }}</td>
                  <td class="p-3 text-right">
                    @if (d.closed) { {{ l.counted === null ? '-' : rwf(l.counted) }} }
                    @else if (d.canClose) {
                      <label class="sr-only" [for]="'de-' + l.method">Counted {{ pretty(l.method) }}</label>
                      <input [id]="'de-' + l.method" class="lx-input !w-36 text-right" type="number" min="0" inputmode="numeric" [value]="counts()[l.method] ?? ''" (input)="setCount(l.method, $any($event.target).value)" />
                    } @else { - }
                  </td>
                  <td class="p-3 text-right" [class]="diff(l) === 0 ? 'text-success' : 'font-semibold text-danger'">{{ diff(l) === null ? '-' : signed(diff(l)!) }}</td>
                </tr>
              }
            </tbody>
            <tfoot><tr class="border-t border-navy/20 font-semibold"><td class="p-3">Total</td><td class="p-3 text-right">{{ rwf(d.expectedTotal) }}</td>
              <td class="p-3 text-right">{{ d.countedTotal === null ? (totalCounted() === null ? '-' : rwf(totalCounted()!)) : rwf(d.countedTotal) }}</td>
              <td class="p-3 text-right">{{ d.differenceTotal === null ? (totalDiff() === null ? '-' : signed(totalDiff()!)) : signed(d.differenceTotal) }}</td></tr></tfoot>
          </table>
        </div>

        @if (d.canClose) {
          <div class="mt-4">
            <label class="lx-label" for="de-notes">Note @if (needsNote()) { <span class="text-danger">(required: the count does not match)</span> } @else { (optional) }</label>
            <textarea id="de-notes" class="lx-input" rows="2" maxlength="1000" [value]="notes()" (input)="notes.set($any($event.target).value)"></textarea>
            <div class="mt-3 flex justify-end"><button class="lx-btn-primary" type="button" [disabled]="busy()" (click)="close()">Close this day</button></div>
          </div>
        }

        <h2 class="mt-8 font-serif text-xl font-semibold text-navy">Payments recorded for this day</h2>
        <div class="lx-card mt-2 overflow-x-auto p-0">
          <table class="lx-table">
            <thead><tr><th class="p-3">Invoice</th><th class="p-3">Client</th><th class="p-3">Method</th><th class="p-3">Reference</th><th class="p-3 text-right">Amount</th><th class="p-3">Recorded by</th></tr></thead>
            <tbody>
              @for (p of d.payments; track $index) {
                <tr class="border-t border-navy/10" [class.line-through]="p.reversed">
                  <td class="p-3">{{ p.invoiceNumber }}</td><td class="p-3">{{ p.clientName }}</td><td class="p-3">{{ pretty(p.method) }}</td>
                  <td class="p-3">{{ p.reference || '-' }}</td><td class="p-3 text-right">{{ rwf(p.amount) }}</td>
                  <td class="p-3">{{ p.recordedBy }}@if (p.reversed) { <span class="lx-badge-neutral ml-1">Reversed</span> }</td>
                </tr>
              } @empty { <tr><td class="p-6 text-center text-navy/70" colspan="6">No payments were recorded for this day.</td></tr> }
            </tbody>
          </table>
        </div>
      }

      <h2 class="mt-8 font-serif text-xl font-semibold text-navy">Recently closed days</h2>
      <div class="lx-card mt-2 overflow-x-auto p-0">
        <table class="lx-table">
          <thead><tr><th class="p-3">Day</th><th class="p-3 text-right">Recorded</th><th class="p-3 text-right">Counted</th><th class="p-3 text-right">Difference</th><th class="p-3">Closed by</th></tr></thead>
          <tbody>
            @for (r of recent(); track r.date) {
              <tr class="border-t border-navy/10"><td class="p-3"><button class="underline" type="button" (click)="pick(r.date)">{{ r.date }}</button></td>
                <td class="p-3 text-right">{{ rwf(r.expected) }}</td><td class="p-3 text-right">{{ rwf(r.counted) }}</td>
                <td class="p-3 text-right" [class]="r.difference === 0 ? 'text-success' : 'font-semibold text-danger'">{{ signed(r.difference) }}</td><td class="p-3">{{ r.closedBy }}</td></tr>
            } @empty { <tr><td class="p-6 text-center text-navy/70" colspan="5">No day has been closed yet.</td></tr> }
          </tbody>
        </table>
      </div>
    </section>
  `,
})
export class DayEndPage {
  private readonly api = inject(ApiService);
  protected readonly pretty = pretty;
  protected readonly rwf = rwf;
  protected readonly max = today();
  protected readonly date = signal(today());
  protected readonly day = signal<Day | null>(null);
  protected readonly recent = signal<Recent[]>([]);
  protected readonly counts = signal<Record<string, string>>({});
  protected readonly notes = signal('');
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  private seq = 0;

  /** The difference for a method: the saved one once closed, otherwise worked out from what is typed. */
  protected diff(l: Line): number | null {
    if (this.day()?.closed) return l.difference;
    const typed = this.counts()[l.method];
    return typed === undefined || typed === '' ? null : Number(typed) - l.expected;
  }

  protected readonly totalCounted = computed<number | null>(() => {
    const d = this.day();
    if (!d) return null;
    const typed = d.lines.map((l) => this.counts()[l.method]).filter((v) => v !== undefined && v !== '');
    return typed.length ? typed.reduce((s, v) => s + Number(v), 0) : null;
  });
  protected readonly totalDiff = computed<number | null>(() => {
    const d = this.day();
    if (!d) return null;
    const diffs = d.lines.map((l) => this.diff(l)).filter((v): v is number => v !== null);
    return diffs.length ? diffs.reduce((s, v) => s + v, 0) : null;
  });
  protected readonly needsNote = computed(() => !!this.day()?.lines.some((l) => { const v = this.diff(l); return v !== null && v !== 0; }));

  protected signed(n: number): string { return (n > 0 ? '+' : '') + rwf(n); }

  constructor() { this.load(); this.loadRecent(); }

  protected pick(d: string): void { if (d) { this.date.set(d); this.notice.set(null); this.load(); } }
  protected setCount(method: string, value: string): void { this.counts.update((c) => ({ ...c, [method]: value })); }

  private load(): void {
    const mine = ++this.seq;
    this.error.set(null);
    this.counts.set({});
    this.notes.set('');
    this.api.get<Day>(`/billing/day-end?date=${this.date()}`).subscribe({
      next: (d) => { if (mine === this.seq) this.day.set(d); },
      error: (e) => { if (mine === this.seq) this.error.set(errorMessage(e)); },
    });
  }

  private loadRecent(): void {
    this.api.get<Recent[]>('/billing/day-end/recent').subscribe({ next: (r) => this.recent.set(r), error: () => undefined });
  }

  protected close(): void {
    const d = this.day();
    if (!d) return;
    // every method that has money must be counted; a method with nothing recorded may be left blank (counted as 0)
    const list = d.lines.filter((l) => l.expected > 0 || this.counts()[l.method] !== undefined && this.counts()[l.method] !== '');
    if (d.lines.some((l) => l.expected > 0 && (this.counts()[l.method] ?? '') === '')) { this.error.set('Count the money held for every method that has payments.'); return; }
    const counts = (list.length ? list : d.lines.slice(0, 1)).map((l) => ({ method: l.method, counted: Number(this.counts()[l.method] || 0) }));
    if (counts.some((c) => !Number.isFinite(c.counted) || c.counted < 0)) { this.error.set('Counts must be zero or more.'); return; }
    this.busy.set(true);
    this.error.set(null);
    this.api.post<Day>('/billing/day-end', { date: d.date, counts, notes: this.notes().trim() || null }).subscribe({
      next: (r) => { this.busy.set(false); this.day.set(r); this.notice.set('The day is closed.'); this.loadRecent(); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

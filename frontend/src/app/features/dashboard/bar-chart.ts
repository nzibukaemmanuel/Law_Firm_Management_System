import { Component, computed, input, signal } from '@angular/core';
import { Count } from '../../core/legal-models';

/**
 * Horizontal bar chart in plain SVG: one hue (magnitude), thin bars with rounded data-ends anchored to the baseline,
 * the value written at the end of each bar (never colour alone), recessive axis, hover/focus highlight and a table view.
 */
@Component({
  selector: 'lx-bar-chart',
  template: `
    @if (items().length === 0) {
      <p class="py-6 text-center text-sm text-navy/60">No data yet.</p>
    } @else {
      <figure>
        @if (!asTable()) {
          <svg [attr.viewBox]="'0 0 ' + width + ' ' + height()" class="w-full" role="img" [attr.aria-label]="label()">
            @for (r of rows(); track r.key) {
              <g [attr.transform]="'translate(0,' + r.y + ')'" tabindex="0" (mouseenter)="active.set(r.key)" (mouseleave)="active.set(null)"
                 (focus)="active.set(r.key)" (blur)="active.set(null)">
                <title>{{ r.label }}: {{ r.value }}</title>
                <rect x="0" y="0" [attr.width]="width" height="26" fill="transparent" />
                <text x="0" y="17" class="fill-navy text-[12px]">{{ r.label }}</text>
                <rect [attr.x]="labelW" y="6" [attr.width]="r.w" height="14" rx="4"
                      [attr.fill]="active() === r.key ? '#C3A36A' : '#244C65'" />
                <text [attr.x]="labelW + r.w + 6" y="17" class="fill-navy text-[12px] font-semibold">{{ r.value }}</text>
              </g>
            }
            <line [attr.x1]="labelW" y1="0" [attr.x2]="labelW" [attr.y2]="height()" stroke="#142C43" stroke-opacity="0.15" />
          </svg>
        } @else {
          <table class="w-full text-left text-sm">
            <caption class="sr-only">{{ label() }}</caption>
            <thead><tr class="text-xs uppercase text-navy/60"><th class="py-1">Item</th><th class="py-1 text-right">Count</th></tr></thead>
            <tbody>@for (i of items(); track i.key) { <tr class="border-t border-navy/5"><td class="py-1">{{ i.label }}</td><td class="py-1 text-right">{{ i.value }}</td></tr> }</tbody>
          </table>
        }
        <button class="mt-2 text-xs text-navy/60 underline hover:text-navy" type="button" (click)="asTable.set(!asTable())">
          {{ asTable() ? 'Show chart' : 'View as table' }}</button>
      </figure>
    }
  `,
})
export class BarChart {
  readonly items = input.required<Count[]>();
  readonly label = input.required<string>();
  protected readonly asTable = signal(false);
  protected readonly active = signal<string | null>(null);
  protected readonly width = 480;
  protected readonly labelW = 150;
  protected readonly height = computed(() => this.items().length * 28);
  protected readonly rows = computed(() => {
    const max = Math.max(1, ...this.items().map((i) => i.value));
    const room = this.width - this.labelW - 40;
    return this.items().map((i, idx) => ({ ...i, y: idx * 28, w: Math.max(3, Math.round((i.value / max) * room)) }));
  });
}

import { Component, ElementRef, HostListener, computed, inject, input, output, signal, viewChild } from '@angular/core';
import { RouterLink } from '@angular/router';
import { Icon, IconName } from './icon';

export interface RowAction {
  id: string;
  label: string;
  icon?: IconName;
  /** Navigates instead of emitting. */
  link?: string | unknown[];
  danger?: boolean;
  /** Draws a divider line above this item. */
  separator?: boolean;
  disabled?: boolean;
}

const MENU_WIDTH = 208;
const ITEM_HEIGHT = 40;

/**
 * "Kebab" actions menu for a table row. The popup is `position: fixed` so the table's horizontal scroll area can't clip it.
 * Keyboard: Enter/Space/ArrowDown opens, arrows move, Home/End jump, Escape closes and returns focus, Tab closes.
 */
@Component({
  selector: 'lx-row-menu',
  imports: [RouterLink, Icon],
  host: { class: 'inline-block', '(keydown.enter)': '$event.stopPropagation()', '(keydown.space)': '$event.stopPropagation()' },
  template: `
    <button #trigger type="button" [class]="triggerClass()"
            aria-haspopup="menu" [attr.aria-expanded]="open()" [attr.aria-label]="label()" (click)="toggle($event)" (keydown.arrowdown)="openFromKey($event)">
      <lx-icon [name]="icon()" />
    </button>
    @if (open()) {
      <div #menu role="menu" [attr.aria-label]="label()" class="fixed z-50 rounded-lg bg-white py-1 text-sm shadow-lg ring-1 ring-navy/10"
           [style.top.px]="pos().top" [style.left.px]="pos().left" [style.width.px]="width()" (keydown)="onKey($event)">
        @for (a of actions(); track a.id) {
          @if (a.separator) { <hr class="my-1 border-navy/10" role="separator" /> }
          @if (a.link) {
            <a role="menuitem" tabindex="-1" [routerLink]="a.link" (click)="close()"
               class="flex items-center gap-2 px-3 py-2 text-navy hover:bg-soft focus-visible:bg-soft focus-visible:outline-none">
              @if (a.icon) { <lx-icon [name]="a.icon" [size]="16" /> }{{ a.label }}</a>
          } @else {
            <button role="menuitem" type="button" tabindex="-1" [disabled]="a.disabled" (click)="pick(a)"
                    class="flex w-full items-center gap-2 px-3 py-2 text-left hover:bg-soft focus-visible:bg-soft focus-visible:outline-none disabled:opacity-50"
                    [class]="a.danger ? 'text-danger' : 'text-navy'">
              @if (a.icon) { <lx-icon [name]="a.icon" [size]="16" /> }{{ a.label }}</button>
          }
        }
      </div>
    }
  `,
})
export class RowMenu {
  readonly actions = input.required<RowAction[]>();
  /** Accessible name, e.g. "Actions for Jane Doe". */
  readonly label = input('Row actions');
  readonly selected = output<string>();
  /** Trigger icon (kebab by default) and the menu width in px. */
  readonly icon = input<IconName>('more');
  readonly width = input(MENU_WIDTH);
  readonly triggerClass = input('rounded-lg p-2 text-navy/70 transition hover:bg-navy/5 hover:text-navy focus-visible:outline-2 focus-visible:outline-gold');
  protected readonly open = signal(false);
  protected readonly pos = signal({ top: 0, left: 0 });
  private readonly trigger = viewChild.required<ElementRef<HTMLButtonElement>>('trigger');
  private readonly menu = viewChild<ElementRef<HTMLElement>>('menu');
  private readonly host = inject<ElementRef<HTMLElement>>(ElementRef);
  private readonly count = computed(() => this.actions().length);

  protected toggle(event: Event): void {
    event.stopPropagation(); // rows can be clickable; the menu must not trigger the row
    if (this.open()) { this.close(); return; }
    this.show();
  }

  protected openFromKey(event: Event): void {
    event.preventDefault();
    if (!this.open()) this.show();
  }

  protected pick(a: RowAction): void {
    this.close();
    this.selected.emit(a.id);
  }

  protected close(returnFocus = false): void {
    this.open.set(false);
    if (returnFocus) this.trigger().nativeElement.focus();
  }

  protected onKey(event: KeyboardEvent): void {
    const items = Array.from(this.menu()?.nativeElement.querySelectorAll<HTMLElement>('[role=menuitem]:not([disabled])') ?? []);
    const at = items.indexOf(document.activeElement as HTMLElement);
    const go = (i: number) => { event.preventDefault(); items[(i + items.length) % items.length]?.focus(); };
    switch (event.key) {
      case 'ArrowDown': go(at + 1); break;
      case 'ArrowUp': go(at - 1); break;
      case 'Home': go(0); break;
      case 'End': go(items.length - 1); break;
      case 'Escape': event.preventDefault(); event.stopPropagation(); this.close(true); break;
      case 'Tab': this.close(); break;
    }
  }

  @HostListener('document:click', ['$event'])
  protected outside(event: Event): void {
    if (this.open() && !this.host.nativeElement.contains(event.target as Node)) this.close();
  }

  @HostListener('window:resize')
  @HostListener('window:scroll')
  protected dismiss(): void { if (this.open()) this.close(); }

  private show(): void {
    const r = this.trigger().nativeElement.getBoundingClientRect();
    const width = this.width();
    const height = this.count() * ITEM_HEIGHT + 8;
    const below = window.innerHeight - r.bottom;
    const top = below < height + 8 && r.top > height ? r.top - height - 4 : r.bottom + 4;
    const left = Math.max(8, Math.min(r.right - width, window.innerWidth - width - 8));
    this.pos.set({ top, left });
    this.open.set(true);
    setTimeout(() => this.menu()?.nativeElement.querySelector<HTMLElement>('[role=menuitem]:not([disabled])')?.focus());
  }
}

import { Directive, DoCheck, ElementRef, OnDestroy, OnInit, afterEveryRender, inject } from '@angular/core';

const CHEVRON = '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" class="shrink-0 text-navy/70"><path d="M6 9l6 6 6-6"/></svg>';
const CHECK = '<svg viewBox="0 0 24 24" width="18" height="18" fill="none" stroke="currentColor" stroke-width="2.25" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true" class="ml-auto shrink-0 text-gold-dark"><path d="M20 6L9 17l-5-5"/></svg>';
let uid = 0;

/**
 * Gives every native `<select class="lx-input">` the Lexora drop-down look (rounded card, roomy rows, check on the chosen
 * one). The real select stays in the page, hidden but in sync, so forms, validation and `(change)` handlers keep working;
 * a button and a listbox are drawn in its place. Keyboard: Enter/Space/arrows open, arrows/Home/End/typing move, Esc closes.
 */
@Directive({
  selector: 'select.lx-input',
  host: { class: 'lx-native-hidden', 'aria-hidden': 'true', tabindex: '-1', '(focus)': 'button?.focus()' },
})
export class LxSelect implements OnInit, DoCheck, OnDestroy {
  private readonly select = inject<ElementRef<HTMLSelectElement>>(ElementRef).nativeElement;
  protected button?: HTMLButtonElement;
  private label?: HTMLSpanElement;
  private panel?: HTMLDivElement;
  private lastClass = '';
  private lastText = '\u0000';
  private lastLabelledBy = '';
  private readonly id = `lx-select-${uid++}`;
  private readonly onDocClick = (e: Event): void => { if (!this.button?.contains(e.target as Node) && !this.panel?.contains(e.target as Node)) this.close(); };
  private readonly onDismiss = (): void => this.close();

  constructor() {
    // Options are bound after the select itself, so re-read the chosen text once the page has finished rendering.
    afterEveryRender(() => this.sync());
  }

  ngOnInit(): void {
    const b = document.createElement('button');
    b.type = 'button';
    b.setAttribute('aria-haspopup', 'listbox');
    b.setAttribute('aria-expanded', 'false');
    b.innerHTML = `<span class="min-w-0 flex-1 truncate"></span>${CHEVRON}`;
    this.label = b.firstElementChild as HTMLSpanElement;
    b.addEventListener('click', () => (this.panel ? this.close() : this.open()));
    b.addEventListener('keydown', (e) => this.onButtonKey(e));
    this.select.after(b);
    this.button = b;
    this.sync();
  }

  ngDoCheck(): void { this.sync(); }

  ngOnDestroy(): void {
    this.close(false);
    this.button?.remove();
  }

  /** Mirror what Angular (or tests) did to the real select: classes, state, chosen text, accessible name. */
  private sync(): void {
    const b = this.button;
    if (!b || !this.label) return;
    const cls = this.select.className;
    if (cls !== this.lastClass) {
      this.lastClass = cls;
      b.className = `${cls.split(/\s+/).filter((c) => c && c !== 'lx-native-hidden').join(' ')} lx-select-btn`;
    }
    b.disabled = this.select.disabled;
    const text = this.select.selectedIndex >= 0 ? (this.select.options[this.select.selectedIndex]?.text ?? '') : '';
    if (text !== this.lastText) { this.lastText = text; this.label.textContent = text || ' '; }
    const lab = this.select.labels?.[0];
    let labelledBy = '';
    if (lab) { if (!lab.id) lab.id = `${this.id}-label`; labelledBy = lab.id; }
    if (labelledBy !== this.lastLabelledBy) {
      this.lastLabelledBy = labelledBy;
      if (labelledBy) b.setAttribute('aria-labelledby', labelledBy); else b.removeAttribute('aria-labelledby');
    }
    const aria = this.select.getAttribute('aria-label');
    if (aria) b.setAttribute('aria-label', aria);
  }

  private onButtonKey(e: KeyboardEvent): void {
    if (['ArrowDown', 'ArrowUp', 'Enter', ' '].includes(e.key)) { e.preventDefault(); e.stopPropagation(); if (!this.panel) this.open(); }
  }

  private open(): void {
    const b = this.button;
    if (!b || this.select.disabled || this.panel) return;
    const panel = document.createElement('div');
    panel.id = `${this.id}-list`;
    panel.setAttribute('role', 'listbox');
    const name = b.getAttribute('aria-label');
    if (name) panel.setAttribute('aria-label', name);
    else if (this.lastLabelledBy) panel.setAttribute('aria-labelledby', this.lastLabelledBy);
    panel.className = 'lx-popup fixed max-h-72 overflow-y-auto';
    const add = (o: HTMLOptionElement): void => {
      const item = document.createElement('button');
      item.type = 'button';
      item.tabIndex = -1;
      item.setAttribute('role', 'option');
      item.className = 'lx-popup-item';
      item.dataset['index'] = String(o.index);
      const chosen = o.index === this.select.selectedIndex;
      item.setAttribute('aria-selected', String(chosen));
      item.disabled = o.disabled;
      const text = document.createElement('span');
      text.className = chosen ? 'font-semibold' : '';
      text.textContent = o.text || ' ';
      item.append(text);
      if (chosen) item.insertAdjacentHTML('beforeend', CHECK);
      item.addEventListener('click', () => this.choose(o.index));
      panel.append(item);
    };
    for (const child of Array.from(this.select.children)) {
      if (child instanceof HTMLOptGroupElement) {
        const h = document.createElement('div');
        h.className = 'px-4 pb-1 pt-2 text-xs font-semibold uppercase tracking-wide text-navy/70';
        h.textContent = child.label;
        panel.append(h);
        Array.from(child.children).forEach((o) => add(o as HTMLOptionElement));
      } else if (child instanceof HTMLOptionElement) add(child);
    }
    panel.addEventListener('keydown', (e) => this.onPanelKey(e));
    b.after(panel);
    this.panel = panel;
    b.setAttribute('aria-expanded', 'true');
    b.setAttribute('aria-controls', panel.id);

    const r = b.getBoundingClientRect();
    const height = Math.min(288, panel.scrollHeight);
    const below = window.innerHeight - r.bottom;
    panel.style.minWidth = `${r.width}px`;
    panel.style.left = `${Math.max(8, Math.min(r.left, window.innerWidth - r.width - 8))}px`;
    panel.style.top = `${below < height + 8 && r.top > height ? r.top - height - 4 : r.bottom + 4}px`;

    document.addEventListener('click', this.onDocClick);
    window.addEventListener('resize', this.onDismiss);
    window.addEventListener('scroll', this.onDismiss);
    const items = this.items();
    (items.find((i) => i.getAttribute('aria-selected') === 'true' && !i.disabled) ?? items.find((i) => !i.disabled))?.focus();
  }

  private close(returnFocus = true): void {
    if (!this.panel) return;
    this.panel.remove();
    this.panel = undefined;
    document.removeEventListener('click', this.onDocClick);
    window.removeEventListener('resize', this.onDismiss);
    window.removeEventListener('scroll', this.onDismiss);
    this.button?.setAttribute('aria-expanded', 'false');
    this.button?.removeAttribute('aria-controls');
    if (returnFocus) this.button?.focus();
  }

  private items(): HTMLButtonElement[] {
    return Array.from(this.panel?.querySelectorAll<HTMLButtonElement>('[role=option]:not(:disabled)') ?? []);
  }

  private onPanelKey(e: KeyboardEvent): void {
    const items = this.items();
    const at = items.indexOf(document.activeElement as HTMLButtonElement);
    const go = (i: number): void => { e.preventDefault(); items[(i + items.length) % items.length]?.focus(); };
    switch (e.key) {
      case 'ArrowDown': go(at + 1); break;
      case 'ArrowUp': go(at - 1); break;
      case 'Home': go(0); break;
      case 'End': go(items.length - 1); break;
      case 'Escape': e.preventDefault(); e.stopPropagation(); this.close(); break;
      case 'Tab': this.close(false); break;
      default:
        if (e.key.length === 1 && !e.ctrlKey && !e.metaKey && !e.altKey) {
          const k = e.key.toLowerCase();
          const hit = [...items.slice(at + 1), ...items.slice(0, at + 1)].find((i) => i.textContent?.trim().toLowerCase().startsWith(k));
          hit?.focus();
        }
    }
  }

  private choose(index: number): void {
    this.select.selectedIndex = index;
    this.select.dispatchEvent(new Event('input', { bubbles: true }));
    this.select.dispatchEvent(new Event('change', { bubbles: true }));
    this.sync();
    this.close();
  }
}

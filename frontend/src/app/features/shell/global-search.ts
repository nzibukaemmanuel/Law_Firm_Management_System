import { Component, ElementRef, computed, inject, signal, viewChild } from '@angular/core';
import { Router } from '@angular/router';
import { ApiService } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';

interface Hit { type: string; id: string; title: string; subtitle: string; }
interface Group { type: string; total: number; hits: Hit[]; }
interface Results { query: string; groups: Group[]; }

const LABEL: Record<string, string> = { CLIENT: 'Clients', MATTER: 'Matters', DOCUMENT: 'Documents', INVOICE: 'Invoices' };
const SEARCHABLE = ['CLIENT_READ', 'MATTER_READ', 'MATTER_READ_ALL', 'DOCUMENT_READ', 'BILLING_READ'];

/** One search box for the header: clients, matters, documents and invoices the person may read. Press / to jump to it. */
@Component({
  selector: 'lx-global-search',
  host: { '(document:keydown)': 'shortcut($event)', '(document:click)': 'outside($event)' },
  template: `
    @if (allowed()) {
      <div class="relative w-full max-w-md" role="search">
        <label class="sr-only" for="gs-input">Search clients, matters, documents and invoices</label>
        <input #box id="gs-input" type="search" class="lx-input !py-1.5 text-sm" placeholder="Search everything  ( / )" autocomplete="off" maxlength="100"
               role="combobox" aria-autocomplete="list" [attr.aria-expanded]="open()" aria-controls="gs-list" [attr.aria-activedescendant]="active() >= 0 ? 'gs-opt-' + active() : null"
               [value]="query()" (input)="type($event)" (keydown)="key($event)" (focus)="open.set(flat().length > 0)" />
        @if (open()) {
          <div id="gs-list" role="listbox" aria-label="Search results" class="absolute left-0 right-0 top-full z-30 mt-1 max-h-96 overflow-y-auto rounded-xl border border-navy/10 bg-white p-2 shadow-lg">
            @for (g of groups(); track g.type) {
              <p class="px-2 pt-2 text-xs font-semibold uppercase tracking-wide text-navy/70">{{ label(g.type) }}@if (g.total > g.hits.length) { <span class="font-normal normal-case"> - {{ g.total }} in all</span> }</p>
              @for (h of g.hits; track h.id) {
                <button type="button" role="option" [id]="'gs-opt-' + indexOf(h)" [attr.aria-selected]="active() === indexOf(h)"
                        class="block w-full rounded-lg px-2 py-1.5 text-left text-sm hover:bg-soft" [class.bg-soft]="active() === indexOf(h)" (click)="go(h)">
                  <span class="block truncate font-medium text-navy">{{ h.title }}</span><span class="block truncate text-xs text-navy/70">{{ h.subtitle }}</span>
                </button>
              }
            }
          </div>
        }
        @if (searched() && !flat().length && query().trim().length >= 2) {
          <p class="absolute left-0 right-0 top-full z-30 mt-1 rounded-xl border border-navy/10 bg-white p-3 text-sm text-navy/70 shadow-lg" role="status">Nothing found for "{{ query().trim() }}".</p>
        }
      </div>
    }
  `,
})
export class GlobalSearch {
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly router = inject(Router);
  private readonly host = inject(ElementRef<HTMLElement>);
  private readonly box = viewChild<ElementRef<HTMLInputElement>>('box');
  private timer: ReturnType<typeof setTimeout> | undefined;
  private sent = 0;

  protected readonly allowed = computed(() => this.auth.hasAny(SEARCHABLE));
  protected readonly query = signal('');
  protected readonly groups = signal<Group[]>([]);
  protected readonly open = signal(false);
  protected readonly searched = signal(false);
  protected readonly active = signal(-1);
  protected readonly flat = computed(() => this.groups().flatMap((g) => g.hits));

  protected label(type: string): string { return LABEL[type] ?? type; }
  protected indexOf(h: Hit): number { return this.flat().indexOf(h); }

  protected type(e: Event): void {
    const q = (e.target as HTMLInputElement).value;
    this.query.set(q);
    clearTimeout(this.timer);
    this.active.set(-1);
    if (q.trim().length < 2) { this.groups.set([]); this.open.set(false); this.searched.set(false); return; }
    this.timer = setTimeout(() => this.run(q.trim()), 250);
  }

  private run(q: string): void {
    const mine = ++this.sent; // a slow answer to an earlier word must not replace a newer one
    this.api.get<Results>('/search?q=' + encodeURIComponent(q)).subscribe({
      next: (r) => { if (mine !== this.sent) return; this.groups.set(r.groups); this.searched.set(true); this.open.set(r.groups.length > 0); },
      error: () => { if (mine !== this.sent) return; this.groups.set([]); this.searched.set(true); this.open.set(false); },
    });
  }

  protected key(e: KeyboardEvent): void {
    const n = this.flat().length;
    if (e.key === 'ArrowDown' && n) { e.preventDefault(); this.open.set(true); this.active.set((this.active() + 1) % n); }
    else if (e.key === 'ArrowUp' && n) { e.preventDefault(); this.active.set((this.active() - 1 + n) % n); }
    else if (e.key === 'Enter' && n) { e.preventDefault(); this.go(this.flat()[this.active() >= 0 ? this.active() : 0]); }
    else if (e.key === 'Escape') { this.open.set(false); this.active.set(-1); }
  }

  protected go(h: Hit): void {
    this.open.set(false);
    this.query.set('');
    this.groups.set([]);
    this.searched.set(false);
    const box = this.box()?.nativeElement;
    if (box) box.value = '';
    if (h.type === 'CLIENT') void this.router.navigate(['/clients', h.id]);
    else if (h.type === 'MATTER') void this.router.navigate(['/matters', h.id]);
    else if (h.type === 'DOCUMENT') void this.router.navigate(['/documents'], { queryParams: { q: h.title } });
    else void this.router.navigate(['/billing'], { queryParams: { invoice: h.id } });
  }

  protected shortcut(e: KeyboardEvent): void {
    const t = e.target as HTMLElement | null;
    const typing = !!t && (t.tagName === 'INPUT' || t.tagName === 'TEXTAREA' || t.tagName === 'SELECT' || t.isContentEditable);
    if (e.key === '/' && !typing && !e.ctrlKey && !e.metaKey && !e.altKey) { e.preventDefault(); this.box()?.nativeElement.focus(); }
  }

  protected outside(e: Event): void {
    if (!(this.host.nativeElement as HTMLElement).contains(e.target as Node)) this.open.set(false);
  }
}

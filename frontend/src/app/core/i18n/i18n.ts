import { Injectable, Pipe, PipeTransform, inject, signal } from '@angular/core';
import { FR } from './fr';
import { RW } from './rw';
import { CLAIMS_FR } from './claims-fr';
import { CLAIMS_RW } from './claims-rw';
import { SHELL_FR } from './shell-fr';
import { SHELL_RW } from './shell-rw';

export type Lang = 'en' | 'rw' | 'fr';
export const LANGS: { code: Lang; label: string }[] = [{ code: 'en', label: 'English' }, { code: 'rw', label: 'Kinyarwanda' }, { code: 'fr', label: 'Français' }];
const KEY = 'lexora.lang';
const DICT: Record<Lang, Record<string, string>> = { en: {}, rw: { ...CLAIMS_RW, ...SHELL_RW, ...RW }, fr: { ...CLAIMS_FR, ...SHELL_FR, ...FR } };

/**
 * Screen language. The English wording is the key, so a phrase that has no translation yet simply shows in English.
 * `{n}`-style placeholders are filled from the params.
 */
@Injectable({ providedIn: 'root' })
export class I18n {
  readonly lang = signal<Lang>(read());

  set(l: Lang): void {
    this.lang.set(l);
    try { localStorage.setItem(KEY, l); } catch { /* private mode: the choice lasts for this visit only */ }
  }

  t(text: string, params?: Record<string, string | number>): string {
    let out = DICT[this.lang()][text] ?? text;
    if (params) for (const [k, v] of Object.entries(params)) out = out.replaceAll(`{${k}}`, String(v));
    return out;
  }
}

function read(): Lang {
  try {
    const v = localStorage.getItem(KEY);
    if (v === 'rw' || v === 'fr' || v === 'en') return v;
  } catch { /* no storage */ }
  return 'en';
}

/** `{{ 'Welcome' | t }}` - impure so it follows the language signal. */
@Pipe({ name: 't', pure: false })
export class TPipe implements PipeTransform {
  private readonly i18n = inject(I18n);
  transform(text: string, params?: Record<string, string | number>): string { return this.i18n.t(text, params); }
}

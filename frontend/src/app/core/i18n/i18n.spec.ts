import { TestBed } from '@angular/core/testing';
import { beforeEach, describe, expect, it } from 'vitest';
import { FR } from './fr';
import { I18n } from './i18n';
import { RW } from './rw';

describe('I18n', () => {
  beforeEach(() => { localStorage.clear(); TestBed.resetTestingModule(); });

  it('shows English unchanged by default', () => {
    expect(TestBed.inject(I18n).t('Welcome')).toBe('Welcome');
  });

  it('translates, remembers the choice and falls back to English for unknown text', () => {
    const i18n = TestBed.inject(I18n);
    i18n.set('fr');
    expect(i18n.t('Welcome')).toBe('Bienvenue');
    expect(i18n.t('A sentence nobody translated')).toBe('A sentence nobody translated');
    expect(localStorage.getItem('lexora.lang')).toBe('fr');
    TestBed.resetTestingModule();
    expect(TestBed.inject(I18n).lang()).toBe('fr');
  });

  it('fills placeholders', () => {
    const i18n = TestBed.inject(I18n);
    i18n.set('rw');
    expect(i18n.t('{n} unpaid invoices', { n: 3 })).toContain('3');
    i18n.set('en');
    expect(i18n.t('{n} unpaid invoices', { n: 3 })).toBe('3 unpaid invoices');
  });

  it('keeps the same placeholders in every translation', () => {
    const tokens = (s: string) => (s.match(/\{\w+\}/g) ?? []).sort().join(',');
    for (const dict of [FR, RW]) for (const [en, tr] of Object.entries(dict)) expect(tokens(tr), en).toBe(tokens(en));
  });

  it('has the same phrases in French and Kinyarwanda', () => {
    expect(Object.keys(RW).sort()).toEqual(Object.keys(FR).sort());
  });
});

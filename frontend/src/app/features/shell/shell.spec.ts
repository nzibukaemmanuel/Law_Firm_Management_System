import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { I18n } from '../../core/i18n/i18n';
import { Shell } from './shell';

const user = { id: 'u1', email: 'a@x', fullName: 'Ada Lovelace', roles: ['LAWYER'], permissions: ['DASHBOARD_VIEW', 'CLIENT_READ', 'MATTER_READ'] };

function setup() {
  TestBed.configureTestingModule({
    providers: [
      provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
      { provide: AuthService, useValue: { user: signal(user), hasAny: (c: string[]) => !c.length || c.some((x) => user.permissions.includes(x)), logout: () => ({ subscribe: () => {} }) } },
    ],
  });
  const f = TestBed.createComponent(Shell);
  f.detectChanges();
  return f;
}

describe('Shell', () => {
  beforeEach(() => localStorage.clear());

  it('shows only permitted links, each with an icon and a visible label', () => {
    const el = setup().nativeElement as HTMLElement;
    const links = Array.from(el.querySelectorAll('nav a')).map((a) => a.textContent!.trim());
    expect(links).toEqual(expect.arrayContaining(['Dashboard', 'Clients', 'Matters', 'My access']));
    expect(links).not.toContain('Users');
    expect(el.querySelectorAll('nav a svg').length).toBe(links.length);
  });

  it('collapses to an icon rail with accessible names, and remembers the choice', () => {
    const f = setup();
    const el = f.nativeElement as HTMLElement;
    const toggle = () => el.querySelector('button[aria-controls="sidebar"][aria-label$="sidebar"]') as HTMLButtonElement;
    expect(toggle().getAttribute('aria-expanded')).toBe('true');

    toggle().click();
    f.detectChanges();
    expect(toggle().getAttribute('aria-expanded')).toBe('false');
    expect(localStorage.getItem('lexora.sidebar.collapsed')).toBe('1');
    const first = el.querySelector('nav a') as HTMLAnchorElement;
    expect(first.getAttribute('aria-label')).toBe('Dashboard');
    expect(first.getAttribute('title')).toBe('Dashboard');
    expect(first.textContent!.trim()).toBe('');

    toggle().click();
    f.detectChanges();
    expect(localStorage.getItem('lexora.sidebar.collapsed')).toBe('0');
    expect((el.querySelector('nav a') as HTMLElement).textContent).toContain('Dashboard');
  });

  it('puts settings (not a bare sign-out button) in the header, with account items and sign out', () => {
    const f = setup();
    const el = f.nativeElement as HTMLElement;
    expect(el.querySelector('header button[aria-label="Sign out"]')).toBeNull();
    const trigger = el.querySelector('header button[aria-label="Settings"]') as HTMLButtonElement;
    expect(trigger.getAttribute('aria-haspopup')).toBe('menu');
    trigger.click();
    f.detectChanges();
    const items = Array.from(el.querySelectorAll('[role=menuitem]')).map((i) => i.textContent!.trim());
    expect(items).toEqual(expect.arrayContaining(['Account & security', 'My access', 'Sign out']));
    expect(items).not.toContain('Users'); // needs USER_READ
  });

  it('lets staff pick their language from the settings menu', () => {
    const f = setup();
    const el = f.nativeElement as HTMLElement;
    (el.querySelector('header button[aria-label="Settings"]') as HTMLButtonElement).click();
    f.detectChanges();
    const item = Array.from(el.querySelectorAll('[role=menuitem]')).find((i) => i.textContent!.includes('Français')) as HTMLElement;
    item.click();
    f.detectChanges();
    expect(TestBed.inject(I18n).lang()).toBe('fr');
    TestBed.inject(I18n).set('en');
  });

  it('offers a skip link and a focusable main landmark', () => {
    const el = setup().nativeElement as HTMLElement;
    expect(el.querySelector('a[href="#main-content"]')?.textContent).toContain('Skip to main content');
    expect(el.querySelector('main#main-content')?.getAttribute('tabindex')).toBe('-1');
  });

  it('offers skip links to the main content, the navigation and the account menu', () => {
    const f = setup();
    document.body.appendChild(f.nativeElement);
    const el = f.nativeElement as HTMLElement;
    const group = el.querySelector('[role=group][aria-label="Skip links"]') as HTMLElement;
    const names = Array.from(group.querySelectorAll('a')).map((a) => a.textContent!.trim());
    expect(names).toEqual(['Skip to main content', 'Skip to navigation', 'Skip to account and settings']);
    expect(group.classList.contains('sr-only')).toBe(true); // hidden until focused

    const click = (name: string) => (Array.from(group.querySelectorAll('a')).find((a) => a.textContent!.includes(name)) as HTMLElement).click();
    click('navigation');
    expect(document.activeElement).toBe(el.querySelector('#main-nav a'));
    click('account');
    expect(document.activeElement).toBe(el.querySelector('header button[aria-label="Settings"]'));
    click('main content');
    expect(document.activeElement).toBe(el.querySelector('main#main-content'));
    f.nativeElement.remove();
  });

  it('offers skip links to the search box and the table only on pages that have them', () => {
    const f = setup();
    document.body.appendChild(f.nativeElement);
    const el = f.nativeElement as HTMLElement;
    const group = el.querySelector('[role=group][aria-label="Skip links"]') as HTMLElement;
    const names = () => Array.from(group.querySelectorAll('a')).map((a) => a.textContent!.trim());
    expect(names()).not.toContain('Skip to search');
    expect(names()).not.toContain('Skip to table');

    // a page with a search box and a table; the links appear when the skip links get focus
    el.querySelector('main')!.insertAdjacentHTML('beforeend',
      '<lx-table-search><input type="search" id="s" /></lx-table-search><table><tbody><tr><td><button id="first">Open</button></td></tr></tbody></table>');
    (group.querySelector('a') as HTMLElement).dispatchEvent(new FocusEvent('focusin', { bubbles: true }));
    f.detectChanges();
    expect(names()).toEqual(expect.arrayContaining(['Skip to search', 'Skip to table']));

    (Array.from(group.querySelectorAll('a')).find((a) => a.textContent!.includes('search')) as HTMLElement).click();
    expect(document.activeElement?.id).toBe('s');
    (Array.from(group.querySelectorAll('a')).find((a) => a.textContent!.includes('table')) as HTMLElement).click();
    expect(document.activeElement?.id).toBe('first');
    f.nativeElement.remove();
  });
});

describe('Shell language', () => {
  afterEach(() => localStorage.removeItem('lexora.lang'));

  it('shows the sidebar, group headings and collapse button in French and in Kinyarwanda', () => {
    localStorage.setItem('lexora.lang', 'fr');
    let el = setup().nativeElement as HTMLElement;
    expect(Array.from(el.querySelectorAll('nav a')).map((a) => a.textContent!.trim())).toEqual(expect.arrayContaining(['Tableau de bord', 'Dossiers', 'Mes accès']));
    expect(el.querySelector('nav')!.textContent).toContain('Espace de travail');
    expect(el.textContent).toContain('Réduire');
    TestBed.resetTestingModule();
    localStorage.setItem('lexora.lang', 'rw');
    el = setup().nativeElement as HTMLElement;
    expect(Array.from(el.querySelectorAll('nav a')).map((a) => a.textContent!.trim())).toEqual(expect.arrayContaining(['Ikibaho', 'Abakiliya']));
  });
});

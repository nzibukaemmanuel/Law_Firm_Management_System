import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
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

  it('offers a skip link and a focusable main landmark', () => {
    const el = setup().nativeElement as HTMLElement;
    expect(el.querySelector('a[href="#main-content"]')?.textContent).toContain('Skip to main content');
    expect(el.querySelector('main#main-content')?.getAttribute('tabindex')).toBe('-1');
  });
});

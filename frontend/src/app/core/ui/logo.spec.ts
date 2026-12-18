import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { Logo } from './logo';

@Component({ imports: [Logo], template: `<lx-logo [variant]="variant" [size]="size" />` })
class Host { variant: 'full' | 'compact' | 'icon' | 'stacked' = 'compact'; size: 'sm' | 'md' | 'lg' = 'md'; }

function render(variant: Host['variant'], size: Host['size'] = 'md') {
  const f = TestBed.createComponent(Host);
  f.componentInstance.variant = variant;
  f.componentInstance.size = size;
  f.detectChanges();
  return f.nativeElement as HTMLElement;
}

describe('Logo', () => {
  it('is announced once as the full product name, whatever the variant', () => {
    for (const v of ['full', 'compact', 'icon', 'stacked'] as const) {
      const el = render(v);
      TestBed.resetTestingModule();
      expect(el.querySelector('[role=img]')!.getAttribute('aria-label')).toBe('LEXORA Law Firm Management System');
    }
  });

  it('shows the shield, the name and the descriptor in the compact version, without the tagline', () => {
    const el = render('compact');
    expect((el.querySelector('img') as HTMLImageElement).getAttribute('src')).toBe('brand/lexora-shield.png');
    expect(el.textContent).toContain('LEXORA');
    expect(el.textContent).toContain('Law Firm Management System');
    expect(el.textContent).not.toContain('Manage with clarity');
  });

  it('stacks the shield above the name and descriptor in the hero version, without the tagline', () => {
    const el = render('stacked');
    expect(el.querySelector('img')).not.toBeNull();
    expect(el.textContent).toContain('LEXORA');
    expect(el.textContent).toContain('Law Firm Management System');
    expect(el.textContent).not.toContain('Manage with clarity');
    expect(el.querySelector('[role=img]')!.className).toContain('flex-col');
  });

  it('adds the tagline in the full version', () => {
    const el = render('full', 'lg');
    expect(el.textContent).toContain('Manage with clarity. Practice with confidence.');
  });

  it('is only the shield in the icon version', () => {
    const el = render('icon', 'sm');
    expect(el.querySelector('img')).not.toBeNull();
    expect(el.textContent!.trim()).toBe('');
  });

  it('keeps the decorative shield image out of the accessibility tree and scales with the size', () => {
    const small = render('icon', 'sm');
    expect(small.querySelector('img')!.getAttribute('alt')).toBe('');
    expect(small.querySelector('img')!.classList.contains('h-9')).toBe(true);
    TestBed.resetTestingModule();
    expect(render('icon', 'lg').querySelector('img')!.classList.contains('h-28')).toBe(true);
  });
});

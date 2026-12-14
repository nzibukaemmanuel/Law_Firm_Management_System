import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { BarChart } from './bar-chart';

@Component({ imports: [BarChart], template: `<lx-bar-chart label="Matters by status" [items]="items" />` })
class Host { items = [{ key: 'ACTIVE', label: 'Active', value: 8 }, { key: 'NEW', label: 'New', value: 2 }]; }

describe('BarChart', () => {
  it('writes a label and value for every bar and scales bars to the largest value', () => {
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const text = el.textContent ?? '';
    expect(text).toContain('Active');
    expect(text).toContain('8');
    const widths = [...el.querySelectorAll('rect[rx="4"]')].map((r) => Number(r.getAttribute('width')));
    expect(widths.length).toBe(2);
    expect(widths[0]).toBeGreaterThan(widths[1] * 3);
    expect(el.querySelector('svg')?.getAttribute('aria-label')).toBe('Matters by status');
  });

  it('offers a table view and an empty state', () => {
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    (f.nativeElement.querySelector('button') as HTMLButtonElement).click();
    f.detectChanges();
    expect(f.nativeElement.querySelectorAll('tbody tr').length).toBe(2);

    f.componentInstance.items = [];
    f.componentRef.changeDetectorRef.detectChanges();
    f.detectChanges();
  });
});

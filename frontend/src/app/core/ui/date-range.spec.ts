import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { DateRange } from './date-range';

@Component({ imports: [DateRange], template: `<lx-date-range [from]="from()" [to]="to()" (fromChange)="from.set($event)" (toChange)="to.set($event)" />` })
class Host { from = signal(''); to = signal(''); }

describe('DateRange', () => {
  it('shows the placeholders, then the chosen dates, and limits each end by the other', () => {
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.textContent).toContain('Start date');
    expect(el.textContent).toContain('End date');
    const [from, to] = Array.from(el.querySelectorAll('input')) as HTMLInputElement[];
    from.value = '2031-03-01'; from.dispatchEvent(new Event('change'));
    to.value = '2031-03-31'; to.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(el.textContent).toContain('Mar 1, 2031');
    expect(el.textContent).toContain('Mar 31, 2031');
    expect(from.max).toBe('2031-03-31');
    expect(to.min).toBe('2031-03-01');
    expect(from.getAttribute('aria-label')).toBe('Start date');
  });
});

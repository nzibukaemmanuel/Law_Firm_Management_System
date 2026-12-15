import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ClientPaging } from './client-paging';
import { TableSearch } from './table-search';

const rows = [
  { id: 'a1', title: 'Land title dispute', client: { name: 'Mukamana Ltd' }, status: 'OPEN', amount: 118000, matterId: 'zzz' },
  { id: 'b2', title: 'Lease review', client: { name: 'Hillside Logistics' }, status: 'DONE', amount: 5000, matterId: 'yyy' },
  { id: 'c3', title: 'Lease renewal', client: { name: 'Mukamana Ltd' }, status: 'OPEN', amount: 7000, matterId: 'xxx' },
];

@Component({ imports: [TableSearch], template: `<lx-table-search [paging]="paging" />@for (r of paging.rows(); track r.id) { <p class="row">{{ r.title }}</p> }` })
class Host { paging = new ClientPaging(() => rows); }

describe('ClientPaging search', () => {
  it('keeps rows that contain every word, in any field, and ignores ids', () => {
    const p = new ClientPaging(() => rows);
    expect(p.total()).toBe(3);
    p.setQuery('lease');
    expect(p.rows().map((r) => r.id)).toEqual(['b2', 'c3']);
    p.setQuery('lease mukamana');
    expect(p.rows().map((r) => r.id)).toEqual(['c3']);
    p.setQuery('118000');
    expect(p.rows().map((r) => r.id)).toEqual(['a1']);
    p.setQuery('zzz'); // a matter id is not searchable
    expect(p.total()).toBe(0);
    p.setQuery('  ');
    expect(p.total()).toBe(3);
    expect(p.all()).toBe(3);
  });

  it('goes back to the first page when the search changes', () => {
    const many = Array.from({ length: 30 }, (_, i) => ({ n: 'item ' + i }));
    const p = new ClientPaging(() => many);
    p.goto(2);
    expect(p.page()).toBe(2);
    p.setQuery('item 1');
    expect(p.page()).toBe(0);
  });
});

describe('TableSearch', () => {
  it('filters the table as you type, shows how many match, and clears', () => {
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const input = el.querySelector('input[type=search]') as HTMLInputElement;
    expect(el.querySelectorAll('.row').length).toBe(3);
    input.value = 'logistics';
    input.dispatchEvent(new Event('input'));
    f.detectChanges();
    expect(el.querySelectorAll('.row').length).toBe(1);
    expect(el.textContent).toContain('1 of 3 shown');
    (el.querySelector('button[aria-label="Clear search"]') as HTMLElement).click();
    f.detectChanges();
    expect(el.querySelectorAll('.row').length).toBe(3);
  });
});

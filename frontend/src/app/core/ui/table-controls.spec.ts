import { Component, signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ClientPaging } from './client-paging';
import { Pager } from './pager';
import { RowAction, RowMenu } from './row-menu';

@Component({
  imports: [Pager, RowMenu],
  template: `
    <lx-pager [page]="page()" [size]="size()" [total]="total()" (pageChange)="page.set($event)" (sizeChange)="size.set($event); page.set(0)" />
    <lx-row-menu [actions]="actions" label="Actions for Jane" (selected)="picked.set($event)" />
  `,
})
class Host {
  page = signal(0);
  size = signal(10);
  total = signal(53);
  picked = signal('');
  actions: RowAction[] = [{ id: 'view', label: 'View' }, { id: 'delete', label: 'Delete', danger: true }];
}

describe('table controls', () => {
  function setup() {
    TestBed.configureTestingModule({ providers: [provideRouter([])] });
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    return { f, el: f.nativeElement as HTMLElement, host: f.componentInstance };
  }

  it('pager shows the range, pages forward and offers rows per page', () => {
    const { f, el, host } = setup();
    expect(el.textContent).toContain('1-10 of 53');
    expect(Array.from(el.querySelectorAll('select option')).map((o) => o.textContent!.trim())).toEqual(['10', '25', '50', '100']);

    (el.querySelector('button[aria-label="Next page"]') as HTMLButtonElement).click();
    f.detectChanges();
    expect(host.page()).toBe(1);
    expect(el.textContent).toContain('11-20 of 53');
    expect(el.querySelector('[aria-current="page"]')?.textContent?.trim()).toBe('2');

    const select = el.querySelector('select') as HTMLSelectElement;
    select.value = '25';
    select.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(host.size()).toBe(25);
    expect(host.page()).toBe(0);
    expect(el.textContent).toContain('1-25 of 53');
  });

  it('pager disables Previous on the first page and hides page buttons when one page is enough', () => {
    const { f, el, host } = setup();
    expect((el.querySelector('button[aria-label="Previous page"]') as HTMLButtonElement).disabled).toBe(true);
    host.total.set(7);
    f.detectChanges();
    expect(el.querySelector('nav[aria-label="Pagination"]')).toBeNull();
    expect(el.textContent).toContain('1-7 of 7');
  });

  it('row menu opens with the keyboard, emits the choice and closes on Escape', () => {
    const { f, el, host } = setup();
    const trigger = el.querySelector('button[aria-haspopup="menu"]') as HTMLButtonElement;
    expect(trigger.getAttribute('aria-label')).toBe('Actions for Jane');
    expect(trigger.getAttribute('aria-expanded')).toBe('false');

    trigger.click();
    f.detectChanges();
    expect(trigger.getAttribute('aria-expanded')).toBe('true');
    const items = Array.from(el.querySelectorAll('[role=menuitem]')) as HTMLElement[];
    expect(items.map((i) => i.textContent!.trim())).toEqual(['View', 'Delete']);

    (el.querySelector('[role=menu]') as HTMLElement).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    f.detectChanges();
    expect(el.querySelector('[role=menu]')).toBeNull();

    trigger.click();
    f.detectChanges();
    (el.querySelectorAll('[role=menuitem]')[1] as HTMLButtonElement).click();
    f.detectChanges();
    expect(host.picked()).toBe('delete');
    expect(el.querySelector('[role=menu]')).toBeNull();
  });

  it('ClientPaging slices in memory and stays valid when the list shrinks', () => {
    const items = signal(Array.from({ length: 25 }, (_, i) => i));
    const p = new ClientPaging(() => items());
    expect(p.rows().length).toBe(10);
    p.goto(2);
    expect(p.rows()).toEqual([20, 21, 22, 23, 24]);
    items.set([1, 2, 3]);
    expect(p.page()).toBe(0);
    expect(p.rows()).toEqual([1, 2, 3]);
    p.setSize(25);
    expect(p.size()).toBe(25);
  });
});

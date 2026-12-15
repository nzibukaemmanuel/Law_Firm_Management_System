import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { TasksPage } from './tasks-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const task = (id: string, priority: string, dueDate: string | null) => ({ id, title: 'Task ' + id, priority, dueDate, status: 'OPEN', assigneeName: 'A', overdue: false });

async function setup(startUrl = '/') {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: () => true, user: () => ({ id: 'u1' }) } }] });
  const router = TestBed.inject(Router);
  await router.navigateByUrl(startUrl);
  const f = TestBed.createComponent(TasksPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  return { f, ctl, router, el: f.nativeElement as HTMLElement };
}
const change = (el: HTMLElement, sel: string, value: string) => {
  const i = el.querySelector(sel) as HTMLInputElement | HTMLSelectElement;
  i.value = value;
  i.dispatchEvent(new Event('change'));
};
const titles = (el: HTMLElement) => Array.from(el.querySelectorAll('tbody tr')).map((r) => r.querySelector('td')?.textContent?.trim());

describe('Tasks filters', () => {
  it('sends the priority and the due-date range to the server, keeps them in the address, and clears them', async () => {
    const { f, ctl, router, el } = await setup();
    ctl.expectOne((r) => r.urlWithParams.endsWith('/tasks?scope=mine&overdue=false')).flush(env([]));
    f.detectChanges();
    expect(el.textContent).not.toContain('Clear filters');

    change(el, '#tf-p', 'URGENT');
    ctl.expectOne((r) => r.urlWithParams.endsWith('/tasks?scope=mine&overdue=false&priority=URGENT')).flush(env([]));
    change(el, '#tf-f', '2031-03-01');
    ctl.expectOne((r) => r.urlWithParams.endsWith('&priority=URGENT&dueFrom=2031-03-01')).flush(env([]));
    change(el, '#tf-t', '2031-03-31');
    ctl.expectOne((r) => r.urlWithParams.endsWith('&priority=URGENT&dueFrom=2031-03-01&dueTo=2031-03-31')).flush(env([]));
    f.detectChanges();
    await f.whenStable();
    expect(router.url).toContain('priority=URGENT');
    expect(router.url).toContain('dueFrom=2031-03-01');
    expect(router.url).toContain('dueTo=2031-03-31');
    expect(el.textContent).toContain('Clear filters');
    expect((el.querySelector('#tf-f') as HTMLInputElement).max).toBe('2031-03-31');
    expect((el.querySelector('#tf-t') as HTMLInputElement).min).toBe('2031-03-01');

    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Clear filters')) as HTMLElement).click();
    ctl.expectOne((r) => r.urlWithParams.endsWith('/tasks?scope=mine&overdue=false')).flush(env([]));
    await f.whenStable();
    expect(router.url).not.toContain('priority');
  });

  it('still filters when the server returns everything', async () => {
    const { f, ctl, el } = await setup('/?priority=URGENT&dueFrom=2031-03-01&dueTo=2031-03-31');
    ctl.expectOne((r) => r.urlWithParams.includes('priority=URGENT')).flush(env([
      task('1', 'URGENT', '2031-03-05'), task('2', 'LOW', '2031-03-06'), task('3', 'URGENT', '2031-04-20'), task('4', 'URGENT', null)]));
    f.detectChanges();
    expect(titles(el)).toEqual(['Task 1']);
  });

  it('comes back to the same scope, filters and page after a reload, and sits beside the scope buttons', async () => {
    const many = Array.from({ length: 25 }, (_, i) => task(String(i), 'HIGH', '2031-03-05'));
    const { f, ctl, el } = await setup('/?scope=all&overdue=true&priority=HIGH&page=2');
    ctl.expectOne((r) => r.urlWithParams.includes('scope=all&overdue=true&priority=HIGH')).flush(env(many));
    f.detectChanges();
    const pressed = Array.from(el.querySelectorAll('button[aria-pressed=true]')).map((b) => b.textContent?.trim());
    expect(pressed).toEqual(['Everything I can see']);
    expect((el.querySelector('#tf-p') as HTMLSelectElement).value).toBe('HIGH');
    expect((el.querySelector('input[type=checkbox]') as HTMLInputElement).checked).toBe(true);
    expect(titles(el)[0]).toBe('Task 10'); // page 2 of 10 per page
    // the filters share a row with the scope buttons
    expect(el.querySelector('#tf-p')?.closest('[role=group]')?.querySelector('button[aria-pressed]')).not.toBeNull();
    // and so does the search box, ahead of the scope buttons
    const group = el.querySelector('[role=group]') as HTMLElement;
    expect(group.firstElementChild?.tagName.toLowerCase()).toBe('lx-table-search');
  });
});

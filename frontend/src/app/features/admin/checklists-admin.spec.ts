import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ChecklistsAdmin } from './checklists-admin';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const tpl = { id: 't1', name: 'New litigation', description: 'Standard start', active: true, items: [
  { title: 'Open the file', dueInDays: 0, priority: 'HIGH' }, { title: 'Review', dueInDays: 30, priority: 'NORMAL' }] };

function open() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(ChecklistsAdmin);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/checklists/manage').flush(env([tpl, { ...tpl, id: 't2', name: 'Old', active: false }]));
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}

const btn = (root: ParentNode, text: string) => Array.from(root.querySelectorAll('button')).find((b) => b.textContent!.trim() === text) as HTMLButtonElement;
const type = (root: ParentNode, sel: string, v: string) => { const i = root.querySelector(sel) as HTMLInputElement; i.value = v; i.dispatchEvent(new Event('input')); };

describe('ChecklistsAdmin', () => {
  beforeEach(() => { HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); }; });

  it('lists checklists with their number of steps and status', () => {
    const { el } = open();
    expect(el.textContent).toContain('New litigation');
    expect(Array.from(el.querySelectorAll('tbody tr:first-child td')).map((c) => c.textContent!.trim().split('\n')[0])).toContain('2');
    expect(Array.from(el.querySelectorAll('tbody td span')).map((s) => s.textContent!.trim())).toEqual(['On', 'Off']);
  });

  it('builds a checklist, dropping empty steps, and saves it', () => {
    const { f, ctl, el } = open();
    btn(el, 'New checklist').click();
    f.detectChanges();
    const body = document.body;
    type(body, '#ck-name', 'Land purchase');
    type(body, '[aria-label="Step title"]', 'Search the title');
    btn(body, 'Add a step').click();
    f.detectChanges();
    btn(body, 'Add a step').click();
    f.detectChanges();
    const titles = body.querySelectorAll('[aria-label="Step title"]');
    expect(titles.length).toBe(3);
    (titles[1] as HTMLInputElement).value = 'Pay the fees';
    titles[1].dispatchEvent(new Event('input'));
    type(body, '[role=group][aria-label="Step 2"] [aria-label="Due after days"]', '5');
    (body.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/checklists');
    expect(req.request.body.items).toEqual([{ title: 'Search the title', dueInDays: null, priority: 'NORMAL' }, { title: 'Pay the fees', dueInDays: 5, priority: 'NORMAL' }]);
    req.flush(env(tpl));
    ctl.expectOne('/api/v1/checklists/manage').flush(env([tpl]));
    f.detectChanges();
    expect(el.textContent).toContain('Checklist saved.');
  });

  it('moves a step down and refuses days that are not a whole number', () => {
    const { f, ctl, el } = open();
    btn(el, 'Edit').click();
    f.detectChanges();
    const body = document.body;
    (body.querySelector('[role=group][aria-label="Step 1"] [aria-label="Move down"]') as HTMLButtonElement).click();
    f.detectChanges();
    expect((body.querySelector('[role=group][aria-label="Step 1"] [aria-label="Step title"]') as HTMLInputElement).value).toBe('Review');
    type(body, '[role=group][aria-label="Step 1"] [aria-label="Due after days"]', '2.5');
    (body.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    f.detectChanges();
    expect(body.querySelector('[role=alert]')!.textContent).toContain('whole number');
    ctl.expectNone((r) => r.method === 'PUT');
  });
});

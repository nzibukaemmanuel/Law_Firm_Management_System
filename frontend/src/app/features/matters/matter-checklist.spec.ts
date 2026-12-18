import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { MatterChecklist } from './matter-checklist';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const tpl = { id: 't1', name: 'New litigation', description: null, items: [
  { title: 'Open the file', dueInDays: 0, priority: 'HIGH' }, { title: 'Send engagement letter', dueInDays: 3, priority: 'NORMAL' }, { title: 'Review', dueInDays: null, priority: 'NORMAL' }] };

async function open(runs: unknown[] = []) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
  const f = TestBed.createComponent(MatterChecklist);
  f.componentRef.setInput('matterId', 'm1');
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  await f.whenStable();
  ctl.expectOne('/api/v1/matters/m1/checklists').flush(env(runs));
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}

function openDialog(f: Awaited<ReturnType<typeof open>>['f'], ctl: HttpTestingController) {
  (f.nativeElement as HTMLElement).querySelector('button')!.click();
  ctl.expectOne('/api/v1/checklists').flush(env([tpl]));
  f.detectChanges();
  const sel = document.body.querySelector('#ck-t') as HTMLSelectElement;
  sel.value = 't1';
  sel.dispatchEvent(new Event('change'));
  f.detectChanges();
}

describe('MatterChecklist', () => {
  beforeEach(() => { HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); }; });

  it('shows what was applied, and says so when nothing was', async () => {
    const a = await open();
    expect(a.el.textContent).toContain('No checklist applied yet.');
    TestBed.resetTestingModule();
    const b = await open([{ templateId: 't1', templateName: 'New litigation', taskCount: 3, appliedBy: 'Ann', appliedAt: '2026-12-18T08:00:00Z' }]);
    expect(b.el.textContent).toContain('New litigation');
    expect(b.el.textContent).toContain('3 tasks, Ann');
  });

  it('lists the steps with their due dates and creates the tasks', async () => {
    const { f, ctl, el } = await open();
    openDialog(f, ctl);
    const steps = (document.body.querySelector('[aria-label="Steps"]') as HTMLElement).textContent!;
    expect(steps).toContain('Open the file due today');
    expect(steps).toContain('Send engagement letter due in 3 days');
    expect(steps).toContain('Review no due date');
    (Array.from(document.body.querySelectorAll('button')).find((b) => b.textContent!.includes('Create the tasks')) as HTMLButtonElement).click();
    const req = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/matters/m1/checklists');
    expect(req.request.body).toEqual({ templateId: 't1', again: false });
    req.flush(env({ tasks: 3 }));
    ctl.expectOne((r) => r.method === 'GET' && r.url === '/api/v1/matters/m1/checklists').flush(env([]));
    f.detectChanges();
    expect(el.textContent).toContain('3 tasks created from "New litigation".');
  });

  it('warns when the checklist was already applied and sends the confirmation', async () => {
    const { f, ctl } = await open([{ templateId: 't1', templateName: 'New litigation', taskCount: 3, appliedBy: 'Ann', appliedAt: '2026-12-18T08:00:00Z' }]);
    openDialog(f, ctl);
    expect(document.body.textContent).toContain('already applied to this matter');
    (Array.from(document.body.querySelectorAll('button')).find((b) => b.textContent!.includes('Apply again')) as HTMLButtonElement).click();
    const req = ctl.expectOne((r) => r.method === 'POST');
    expect(req.request.body.again).toBe(true);
    req.flush(env({ tasks: 3 }));
  });
});

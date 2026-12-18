import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { MatterDetailPage } from './matter-detail';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const matter = { id: 'm1', reference: 'MT-2026-00001', title: 'Land dispute', status: 'ACTIVE', priority: 'MEDIUM', clientId: 'c1', openedOn: '2026-12-01',
  parties: [], lawyers: [], access: { canWrite: false, canAssign: false, canViewPrivileged: true }, createdAt: '2026-12-01T08:00:00Z', updatedAt: '2026-12-01T08:00:00Z' };
const future = new Date(Date.now() + 5 * 86400000).toISOString();
const entries = [
  { kind: 'CALENDAR', id: 'e1', at: future, type: 'HEARING', title: 'Hearing at the High Court', privileged: false, actor: 'Ann' },
  { kind: 'TASK', id: 't1', at: '2026-12-03T08:00:00Z', type: 'TASK_SET', title: 'Task set: Draft the reply', privileged: false, actor: 'Ann' },
  { kind: 'TASK', id: 't1', at: '2026-12-04T08:00:00Z', type: 'TASK_DONE', title: 'Task completed: Draft the reply', privileged: false, actor: 'Ben' },
  { kind: 'DOCUMENT', id: 'd1', at: '2026-12-02T08:00:00Z', type: 'DOCUMENT_ADDED', title: 'Document added: Engagement letter', privileged: false, actor: 'Ann' },
  { kind: 'ASSIGNMENT', id: 'a1', at: '2026-12-01T08:00:00Z', type: 'ASSIGNMENT', title: 'Ann assigned as lead lawyer', privileged: false, actor: 'Ann' },
];

function open() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: () => true } }] });
  const f = TestBed.createComponent(MatterDetailPage);
  f.componentRef.setInput('id', 'm1');
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/matters/m1').flush(env(matter));
  f.detectChanges();
  const el = f.nativeElement as HTMLElement;
  (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Timeline') as HTMLButtonElement).click();
  ctl.expectOne('/api/v1/matters/m1/timeline').flush(env(entries));
  f.detectChanges();
  return { f, el };
}

const chip = (el: HTMLElement, label: string) => Array.from(el.querySelectorAll('[aria-label="Filter the timeline"] button')).find((b) => b.textContent?.trim() === label) as HTMLButtonElement;

describe('Matter timeline kinds', () => {
  it('shows every kind of entry, and marks a coming hearing as upcoming', () => {
    const { el } = open();
    const text = el.textContent ?? '';
    for (const t of ['Hearing at the High Court', 'Task set: Draft the reply', 'Task completed: Draft the reply', 'Engagement letter', 'assigned as lead lawyer']) expect(text).toContain(t);
    expect(el.querySelectorAll('li.border-l-2').length).toBe(5);
    expect(text).toContain('Upcoming');
  });

  it('filters to one group and back', () => {
    const { f, el } = open();
    chip(el, 'Tasks').click(); f.detectChanges();
    expect(el.querySelectorAll('li.border-l-2').length).toBe(2);
    expect(el.textContent).not.toContain('Engagement letter');
    chip(el, 'Hearings and dates').click(); f.detectChanges();
    expect(el.querySelectorAll('li.border-l-2').length).toBe(1);
    chip(el, 'Everything').click(); f.detectChanges();
    expect(el.querySelectorAll('li.border-l-2').length).toBe(5);
  });
});

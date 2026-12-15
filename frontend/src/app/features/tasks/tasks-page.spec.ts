import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../../core/auth/auth.service';
import { TasksPage } from './tasks-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

function setup() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
    { provide: AuthService, useValue: { hasAny: () => true, user: () => ({ id: 'u1' }) } }] });
  const f = TestBed.createComponent(TasksPage);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne((r) => r.url.endsWith('/tasks') && r.params.get('scope') === 'mine' || r.urlWithParams.includes('/tasks?scope=mine&overdue=false')).flush(env([]));
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}
const change = (el: HTMLElement, sel: string, value: string) => {
  const i = el.querySelector(sel) as HTMLInputElement | HTMLSelectElement;
  i.value = value;
  i.dispatchEvent(new Event('change'));
};

describe('Tasks filters', () => {
  it('sends the priority and the due-date range to the server and can clear them', () => {
    const { f, ctl, el } = setup();
    expect(el.textContent).not.toContain('Clear filters');

    change(el, '#tf-p', 'URGENT');
    ctl.expectOne((r) => r.urlWithParams.endsWith('/tasks?scope=mine&overdue=false&priority=URGENT')).flush(env([]));
    change(el, '#tf-f', '2031-03-01');
    ctl.expectOne((r) => r.urlWithParams.endsWith('&priority=URGENT&dueFrom=2031-03-01')).flush(env([]));
    change(el, '#tf-t', '2031-03-31');
    ctl.expectOne((r) => r.urlWithParams.endsWith('&priority=URGENT&dueFrom=2031-03-01&dueTo=2031-03-31')).flush(env([]));
    f.detectChanges();
    expect(el.textContent).toContain('Clear filters');
    expect((el.querySelector('#tf-f') as HTMLInputElement).max).toBe('2031-03-31');
    expect((el.querySelector('#tf-t') as HTMLInputElement).min).toBe('2031-03-01');

    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent?.includes('Clear filters')) as HTMLElement).click();
    ctl.expectOne((r) => r.urlWithParams.endsWith('/tasks?scope=mine&overdue=false')).flush(env([]));
  });
});

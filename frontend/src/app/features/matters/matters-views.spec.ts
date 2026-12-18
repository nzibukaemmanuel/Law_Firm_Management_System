import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { MattersList, VIEWS_KEY } from './matters-list';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const item = (id: string, ref: string) => ({ id, reference: ref, title: 'T ' + ref, status: 'ACTIVE', priority: 'LOW', clientId: 'c1', openedOn: '2026-01-01', updatedAt: '2026-12-01T00:00:00Z' });
const page = { items: [item('m1', 'R-1'), item('m2', 'R-2')], page: 0, size: 10, totalElements: 2, totalPages: 1 };

function setup(can = true) {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  localStorage.removeItem(VIEWS_KEY);
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: () => can } }] });
  const f = TestBed.createComponent(MattersList);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne((r) => r.url.endsWith('/matter-categories')).flush(env([]));
  ctl.expectOne((r) => r.url.includes('/matters?')).flush(env(page));
  f.detectChanges();
  return { f, c: f.componentInstance as any, el: f.nativeElement as HTMLElement, ctl };
}

describe('Matters list saved views', () => {
  it('saves, re-applies and deletes a filter view in this browser', () => {
    const { f, c, ctl } = setup();
    c.q.setValue('land', { emitEvent: false });
    c.status.setValue('ACTIVE', { emitEvent: false });
    c.viewName.setValue('My land cases');
    c.saveView();
    expect(JSON.parse(localStorage.getItem(VIEWS_KEY)!)[0]).toEqual({ name: 'My land cases', q: 'land', status: 'ACTIVE', category: '', priority: '' });
    c.q.setValue('', { emitEvent: false });
    c.applyView('My land cases');
    const url = ctl.expectOne((r) => r.url.includes('/matters?')).request.url;
    expect(url).toContain('q=land');
    expect(url).toContain('status=ACTIVE');
    f.detectChanges();
    c.deleteView('My land cases');
    expect(JSON.parse(localStorage.getItem(VIEWS_KEY)!)).toEqual([]);
  });

  it('survives damaged saved views', () => {
    localStorage.setItem(VIEWS_KEY, '{not json');
    HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: AuthService, useValue: { hasAny: () => true } }] });
    const f = TestBed.createComponent(MattersList);
    expect((f.componentInstance as any).views()).toEqual([]);
  });
});

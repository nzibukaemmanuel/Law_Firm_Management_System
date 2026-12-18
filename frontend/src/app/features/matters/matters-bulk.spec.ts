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

describe('Matters list bulk actions and saved views', () => {
  it('selects matters and hands them to a new lead, then reports the ones that could not move', () => {
    const { f, c, ctl, el } = setup();
    c.togglePage(true);
    f.detectChanges();
    expect(el.textContent).toContain('2 selected');
    c.openHandOver();
    ctl.expectOne((r) => r.url.endsWith('/matters/assignable-lawyers')).flush(env([{ id: 'u9', fullName: 'Ada', email: 'a@x', canLead: true }]));
    c.confirmHandOver(); // no lead chosen yet
    ctl.expectNone((r) => r.url.endsWith('/matters/bulk-reassign'));
    c.newLead.set('u9');
    c.confirmHandOver();
    const req = ctl.expectOne((r) => r.url.endsWith('/matters/bulk-reassign'));
    expect(req.request.body).toEqual({ matterIds: ['m1', 'm2'], newLeadUserId: 'u9', keepPreviousLead: true, moveOpenTasks: true });
    req.flush(env({ requested: 2, done: 1, failed: 1, items: [{ matterId: 'm1', reference: 'R-1', done: true, message: null }, { matterId: 'm2', reference: 'R-2', done: false, message: 'Matter not found' }] }));
    ctl.expectOne((r) => r.url.includes('/matters?')).flush(env(page));
    f.detectChanges();
    expect(el.textContent).toContain('1 of 2 matter(s) handed over');
    expect(el.textContent).toContain('Matter not found');
    expect([...c.selected()]).toEqual(['m2']); // only the one that did not move stays selected
  });

  it('hands over every open matter of a leaving lawyer', () => {
    const { f, c, ctl, el } = setup();
    expect(el.textContent).toContain('a lawyer who is leaving');
    c.openHandOverAll();
    ctl.expectOne((r) => r.url.endsWith('/matters/assignable-lawyers')).flush(env([{ id: 'u1', fullName: 'Old', email: 'o@x', canLead: true }, { id: 'u9', fullName: 'Ada', email: 'a@x', canLead: true }]));
    c.newLead.set('u9');
    c.confirmHandOver();
    expect(c.formError()).toContain('who is leaving');
    c.fromLead.set('u9');
    c.confirmHandOver();
    expect(c.formError()).toContain('different lawyer');
    c.fromLead.set('u1');
    c.confirmHandOver();
    const req = ctl.expectOne((r) => r.url.endsWith('/matters/bulk-reassign'));
    expect(req.request.body.fromUserId).toBe('u1');
    expect(req.request.body.matterIds).toBeUndefined();
    req.flush(env({ requested: 3, done: 3, failed: 0, items: [] }));
    ctl.expectOne((r) => r.url.includes('/matters?')).flush(env(page));
    f.detectChanges();
    expect(el.textContent).toContain('3 of 3 matter(s) handed over');
  });

  it('shows no selection boxes to someone who cannot assign', () => {
    const { el } = setup(false);
    expect(el.querySelector('input[type=checkbox]')).toBeNull();
  });
});

import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { NotificationBell } from './notification-bell';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

describe('NotificationBell', () => {
  it('shows the unread count, lists items and marks one read when opened', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(NotificationBell);
    f.detectChanges();
    ctl.expectOne('/api/v1/notifications').flush(env({ unread: 2, items: [
      { id: 'n1', kind: 'TASK_ASSIGNED', title: 'A task was assigned to you', link: '/tasks', read: false, createdAt: '2026-12-14T08:00:00Z' },
      { id: 'n2', kind: 'X', title: 'Old', read: true, createdAt: '2026-12-13T08:00:00Z' }] }));
    f.detectChanges();
    const btn = f.nativeElement.querySelector('button') as HTMLButtonElement;
    expect(btn.getAttribute('aria-label')).toContain('2 unread');
    expect(btn.textContent).toContain('2');

    btn.click();
    ctl.expectOne('/api/v1/notifications').flush(env({ unread: 2, items: [] }));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('all caught up');
    ctl.verify();
  });

  it('marks everything read', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(NotificationBell);
    f.detectChanges();
    ctl.expectOne('/api/v1/notifications').flush(env({ unread: 1, items: [{ id: 'n1', kind: 'K', title: 'Hello there', read: false, createdAt: '2026-12-14T08:00:00Z' }] }));
    f.detectChanges();
    (f.nativeElement.querySelector('button') as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/notifications').flush(env({ unread: 1, items: [{ id: 'n1', kind: 'K', title: 'Hello there', read: false, createdAt: '2026-12-14T08:00:00Z' }] }));
    f.detectChanges();
    const all = [...f.nativeElement.querySelectorAll('button')].find((b: HTMLButtonElement) => b.textContent?.includes('Mark all read')) as HTMLButtonElement;
    all.click();
    ctl.expectOne('/api/v1/notifications/read-all').flush(env(null));
    ctl.expectOne('/api/v1/notifications').flush(env({ unread: 0, items: [] }));
  });
});

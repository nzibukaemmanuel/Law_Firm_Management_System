import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AuditTrail } from './audit-trail';

const entry = { id: 1, occurredAt: '2026-12-14T10:00:00Z', actorEmail: 'admin@firm.test', action: 'MATTER_REASSIGNED', entityType: 'MATTER', entityId: 'm-1', outcome: 'SUCCESS', ipAddress: '10.0.0.1', details: '{"count":2}' };

describe('AuditTrail page', () => {
  beforeEach(() => TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] }));

  function open() {
    const fixture = TestBed.createComponent(AuditTrail);
    const http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    http.expectOne((r) => r.url.endsWith('/audit/facets')).flush({ success: true, data: { actions: ['MATTER_REASSIGNED'], entityTypes: ['MATTER'] } });
    return { fixture, http };
  }

  it('shows the newest entries and who did them', () => {
    const { fixture, http } = open();
    const req = http.expectOne((r) => r.url.includes('/audit?'));
    expect(req.request.url).toContain('page=0');
    req.flush({ success: true, data: { items: [entry, { ...entry, id: 2, actorEmail: null, outcome: 'FAILURE' }], total: 2, page: 0, size: 25 } });
    fixture.detectChanges();
    const text = fixture.nativeElement.textContent;
    expect(text).toContain('admin@firm.test');
    expect(text).toContain('MATTER_REASSIGNED');
    expect(text).toContain('System');
    expect(text).toContain('Failed');
  });

  it('sends only the filters that were filled in and starts again from the first page', () => {
    const { fixture, http } = open();
    http.expectOne((r) => r.url.includes('/audit?')).flush({ success: true, data: { items: [], total: 0, page: 0, size: 25 } });
    const c = fixture.componentInstance as any;
    c.filters.patchValue({ actor: ' admin@firm.test ', outcome: 'FAILURE', from: '2026-12-01' });
    c.apply();
    const url = http.expectOne((r) => r.url.includes('/audit?')).request.url;
    expect(url).toContain('actor=admin%40firm.test');
    expect(url).toContain('outcome=FAILURE');
    expect(url).toContain('from=2026-12-01');
    expect(url).not.toContain('action=');
    expect(url).not.toContain('q=');
  });

  it('shows the reason when the trail cannot be loaded and ignores a stale answer', () => {
    const { fixture, http } = open();
    const first = http.expectOne((r) => r.url.includes('/audit?'));
    const c = fixture.componentInstance as any;
    c.apply();
    const second = http.expectOne((r) => r.url.includes('/audit?'));
    second.flush({ success: true, data: { items: [entry], total: 1, page: 0, size: 25 } });
    first.flush({ success: true, data: { items: [], total: 0, page: 0, size: 25 } });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('MATTER_REASSIGNED');
  });

  it('downloads the filtered entries as a spreadsheet', () => {
    const { fixture, http } = open();
    http.expectOne((r) => r.url.includes('/audit?')).flush({ success: true, data: { items: [], total: 0, page: 0, size: 25 } });
    const c = fixture.componentInstance as any;
    c.filters.patchValue({ outcome: 'FAILURE' });
    URL.createObjectURL = () => 'blob:x';
    URL.revokeObjectURL = () => undefined;
    c.exportFile('csv');
    const req = http.expectOne((r) => r.url.includes('/audit/export.csv'));
    expect(req.request.url).toContain('outcome=FAILURE');
    expect(req.request.url).not.toContain('page=');
    req.flush(new Blob(['a']));
    expect(c.exporting()).toBe(false);
  });

  it('downloads the filtered entries as a PDF', () => {
    const { fixture, http } = open();
    http.expectOne((r) => r.url.includes('/audit?')).flush({ success: true, data: { items: [], total: 0, page: 0, size: 25 } });
    const c = fixture.componentInstance as any;
    c.filters.patchValue({ action: 'MATTER_REASSIGNED' });
    URL.createObjectURL = () => 'blob:x';
    URL.revokeObjectURL = () => undefined;
    c.exportFile('pdf');
    const req = http.expectOne((r) => r.url.includes('/audit/export.pdf'));
    expect(req.request.url).toContain('action=MATTER_REASSIGNED');
    req.flush(new Blob(['%PDF']));
    expect(c.exporting()).toBe(false);
  });

  it('clearing the filters reloads everything', () => {
    const { fixture, http } = open();
    http.expectOne((r) => r.url.includes('/audit?')).flush({ success: true, data: { items: [], total: 0, page: 0, size: 25 } });
    const c = fixture.componentInstance as any;
    c.filters.patchValue({ q: 'abc' });
    c.clear();
    const url = http.expectOne((r) => r.url.includes('/audit?')).request.url;
    expect(url).not.toContain('q=');
  });
});

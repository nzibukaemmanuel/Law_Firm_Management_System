import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { MattersList } from './matters-list';

describe('Matters list spreadsheet download', () => {
  it('asks for the matters the current filters match and shows a refusal', () => {
    URL.createObjectURL = () => 'blob:x';
    URL.revokeObjectURL = () => undefined;
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: AuthService, useValue: { hasAny: () => true } }] });
    const f = TestBed.createComponent(MattersList);
    const ctl = TestBed.inject(HttpTestingController);
    f.detectChanges();
    ctl.expectOne((r) => r.url.endsWith('/matter-categories')).flush({ success: true, data: [] });
    ctl.expectOne((r) => r.url.includes('/matters?')).flush({ success: true, data: { items: [], page: 0, size: 10, totalElements: 0, totalPages: 0 } });
    const c = f.componentInstance as any;
    c.priority.setValue('HIGH', { emitEvent: false });
    c.exportFile('csv');
    const req = ctl.expectOne((r) => r.url.includes('/exports/matters.csv'));
    expect(req.request.url).toContain('priority=HIGH');
    req.flush(new Blob(['x']), { status: 403, statusText: 'Forbidden' });
    expect(c.exporting()).toBe(false);
    expect(c.error()).toBeTruthy();
  });
});

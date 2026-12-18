import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { ClientsList } from './clients-list';

describe('Clients list spreadsheet download', () => {
  it('asks for the clients the current filters match', () => {
    URL.createObjectURL = () => 'blob:x';
    URL.revokeObjectURL = () => undefined;
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]), { provide: AuthService, useValue: { hasAny: () => true } }] });
    const f = TestBed.createComponent(ClientsList);
    const ctl = TestBed.inject(HttpTestingController);
    f.detectChanges();
    ctl.expectOne((r) => r.url.includes('/clients?')).flush({ success: true, data: { items: [], page: 0, size: 10, totalElements: 0, totalPages: 0 } });
    const c = f.componentInstance as any;
    c.q.setValue('land', { emitEvent: false });
    c.status.setValue('ACTIVE', { emitEvent: false });
    c.exportFile('csv');
    const req = ctl.expectOne((r) => r.url.includes('/exports/clients.csv'));
    expect(req.request.url).toContain('q=land');
    expect(req.request.url).toContain('status=ACTIVE');
    req.flush(new Blob(['a']));
    expect(c.exporting()).toBe(false);
    c.exportFile('pdf');
    const pdf = ctl.expectOne((r) => r.url.includes('/exports/clients.pdf'));
    expect(pdf.request.url).toContain('q=land');
    pdf.flush(new Blob(['%PDF']));
    expect(c.exporting()).toBe(false);
  });
});

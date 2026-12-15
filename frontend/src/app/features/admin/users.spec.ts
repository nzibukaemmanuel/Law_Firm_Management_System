import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../../core/auth/auth.service';
import { Users } from './users';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const role = (code: string) => ({ id: code, code, name: code, systemRole: true, permissions: [] });

describe('Users', () => {
  it('does not offer the client role: portal access is granted from the client page', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
      { provide: AuthService, useValue: { hasAny: () => true, user: () => ({ id: 'u1' }) } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(Users);
    f.detectChanges();
    ctl.expectOne('/api/v1/roles').flush(env([role('ADMINISTRATOR'), role('LAWYER'), role('CLIENT')]));
    ctl.match((r) => r.url.includes('/users')).forEach((r) => r.flush(env({ items: [], page: 0, size: 20, totalElements: 0, totalPages: 0 })));
    const offered = (f.componentInstance as unknown as { roles(): { code: string }[] }).roles().map((r) => r.code);
    expect(offered).toEqual(['ADMINISTRATOR', 'LAWYER']);
  });
});

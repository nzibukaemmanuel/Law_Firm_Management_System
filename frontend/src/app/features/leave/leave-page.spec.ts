import { signal } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { AuthService } from '../../core/auth/auth.service';
import { LeavePage } from './leave-page';

const req = { id: 'r1', userId: 'u2', userName: 'Grace', type: 'ANNUAL', typeName: 'Annual leave', startDate: '2030-03-04', endDate: '2030-03-08', days: 5, reason: null, status: 'PENDING', decisionNote: null, decidedByName: null };

function setup(permissions: string[]) {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
    { provide: AuthService, useValue: { user: signal({ id: 'u1', permissions }) } }] });
  const fixture = TestBed.createComponent(LeavePage);
  const http = TestBed.inject(HttpTestingController);
  fixture.detectChanges();
  return { fixture, http };
}

describe('LeavePage', () => {
  it('shows balances and the user\'s own requests, and no approvals for a normal member of staff', () => {
    const { fixture, http } = setup(['LEAVE_REQUEST']);
    http.expectOne((r) => r.url.includes('/leave/balance')).flush({ success: true, data: [{ code: 'ANNUAL', name: 'Annual leave', entitlement: 18, used: 2, pending: 0, remaining: 16 }] });
    http.expectOne((r) => r.url.endsWith('/leave/types')).flush({ success: true, data: [{ code: 'ANNUAL', name: 'Annual leave', active: true }] });
    http.expectOne((r) => r.url.endsWith('/leave/requests/mine')).flush({ success: true, data: [{ ...req, userId: 'u1' }] });
    http.expectNone((r) => r.url.includes('/leave/requests?status'));
    fixture.detectChanges();
    const text = fixture.nativeElement.textContent;
    expect(text).toContain('16 left');
    expect(text).toContain('Annual leave');
    expect(text).not.toContain('Waiting for your decision');
  });

  it('lets an approver approve someone else\'s pending request', () => {
    const { fixture, http } = setup(['LEAVE_REQUEST', 'LEAVE_APPROVE']);
    http.expectOne((r) => r.url.includes('/leave/balance')).flush({ success: true, data: [] });
    http.expectOne((r) => r.url.endsWith('/leave/types')).flush({ success: true, data: [] });
    http.expectOne((r) => r.url.endsWith('/leave/requests/mine')).flush({ success: true, data: [] });
    http.expectOne((r) => r.url.includes('/leave/requests?status=PENDING')).flush({ success: true, data: [req] });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Grace');
    (fixture.componentInstance as any).approve(req);
    http.expectOne((r) => r.url.endsWith('/leave/requests/r1/approve')).flush({ success: true, data: {} });
    http.match(() => true).forEach((r) => r.flush({ success: true, data: [] }));
  });
});

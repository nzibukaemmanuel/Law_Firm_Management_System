import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApprovalsPage } from './approvals-page';

const base = { action: 'CREDIT_NOTE', entityId: 'i1', entityLabel: 'LEX-2026-0001', status: 'PENDING', requestedById: 'u2', requestedAt: '2030-01-01T08:00:00Z', decidedBy: null, decidedAt: null, decisionNote: null, canCancel: false };

describe('ApprovalsPage', () => {
  it('lists waiting requests and approves one that someone else asked for', () => {
    HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const fixture = TestBed.createComponent(ApprovalsPage);
    const http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    http.expectOne((r) => r.url.endsWith('/approvals?status=PENDING')).flush({ success: true, data: [
      { ...base, id: 'a1', summary: 'Credit note of RWF 5000 on LEX-2026-0001: Goodwill', requestedBy: 'Grace', canDecide: true },
      { ...base, id: 'a2', action: 'REFUND', summary: 'Refund of RWF 100', requestedBy: 'Me', requestedById: 'u1', canDecide: false, canCancel: true },
    ] });
    fixture.detectChanges();
    const el: HTMLElement = fixture.nativeElement;
    expect(el.textContent).toContain('Credit note of RWF 5000');
    expect(el.textContent).toContain('Refund of RWF 100');

    const triggers = el.querySelectorAll('button[aria-haspopup=menu]');
    expect(triggers.length).toBe(2); // each row has its own menu (approve/reject, or withdraw for your own)
    (triggers[0] as HTMLButtonElement).click();
    fixture.detectChanges();
    const approve = Array.from(el.querySelectorAll('[role=menuitem]')).find((b) => b.textContent?.includes('Approve')) as HTMLElement;
    approve.click();
    http.expectOne((r) => r.url.endsWith('/approvals/a1/approve') && r.method === 'POST').flush({ success: true, data: {} });
    http.match(() => true);
  });
});

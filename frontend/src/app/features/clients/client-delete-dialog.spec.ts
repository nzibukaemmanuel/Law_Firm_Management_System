import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { ClientDeleteDialog, DeleteOutcome } from './client-delete-dialog';

@Component({
  imports: [ClientDeleteDialog],
  template: `<lx-client-delete-dialog [client]="c" (done)="outcome = $event" />`,
})
class Host { c = { id: 'c1', reference: 'CL-2026-00007', displayName: 'Acme Ltd' }; outcome: DeleteOutcome | null = null; }

function setup() {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(Host);
  f.detectChanges();
  const el: HTMLElement = f.nativeElement;
  const type = (id: string, v: string) => { const i = el.querySelector<HTMLInputElement>('#' + id)!; i.value = v; i.dispatchEvent(new Event('input')); f.detectChanges(); };
  const button = () => [...el.querySelectorAll('button')].find((b) => b.textContent!.includes('Delete permanently'))!;
  return { f, el, type, button, ctl: TestBed.inject(HttpTestingController) };
}

describe('ClientDeleteDialog', () => {
  it('stays disabled until a reason and the exact reference are typed', () => {
    const { type, button } = setup();
    expect(button().disabled).toBe(true);
    type('del-reason', 'Opened by mistake');
    expect(button().disabled).toBe(true);
    type('del-ref', 'CL-2026-0000');
    expect(button().disabled).toBe(true);
    type('del-ref', 'CL-2026-00007');
    expect(button().disabled).toBe(false);
  });

  it('posts the reason and reports that the deletion went for approval', () => {
    const { f, type, button, ctl } = setup();
    type('del-reason', ' Opened by mistake ');
    type('del-ref', 'CL-2026-00007');
    button().click();
    const req = ctl.expectOne('/api/v1/clients/c1/delete');
    expect(req.request.body).toEqual({ reason: 'Opened by mistake' });
    req.flush({ success: true, timestamp: 'x', data: { deleted: false, approval: { id: 'a1' } } });
    expect(f.componentInstance.outcome).toBe('SENT_FOR_APPROVAL');
  });

  it('shows the server reason when the client still has records', () => {
    const { f, el, type, button, ctl } = setup();
    type('del-reason', 'Cleanup');
    type('del-ref', 'CL-2026-00007');
    button().click();
    ctl.expectOne('/api/v1/clients/c1/delete').flush({ success: false, error: { code: 'CLIENT_HAS_RECORDS', message: 'Cannot delete: 2 matters' } }, { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(el.textContent).toContain('Cannot delete: 2 matters');
    expect(f.componentInstance.outcome).toBeNull();
  });
});

import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { MatterDetailPage } from './matter-detail';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const matter = { id: 'm1', reference: 'MT-2026-00001', title: 'Land dispute', status: 'ACTIVE', priority: 'MEDIUM', clientId: 'c1', openedOn: '2026-12-01',
  parties: [], lawyers: [], access: { canWrite: true, canAssign: false, canViewPrivileged: true }, createdAt: '2026-12-01T08:00:00Z', updatedAt: '2026-12-01T08:00:00Z' };
const items = [{ code: 'OPEN_TASKS', label: 'Tasks not done', count: 2, amount: 0 }, { code: 'UNPAID_INVOICES', label: 'Invoices with a balance to pay (RWF)', count: 1, amount: 118000 }];

function chooseClose(result: unknown) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: () => true } }] });
  const f = TestBed.createComponent(MatterDetailPage);
  f.componentRef.setInput('id', 'm1');
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/matters/m1').flush(env(matter));
  f.detectChanges();
  const el = document.body;
  (Array.from((f.nativeElement as HTMLElement).querySelectorAll('button')).find((b) => b.textContent?.trim() === 'Change status') as HTMLButtonElement).click();
  f.detectChanges();
  const select = el.querySelector('#st-s') as HTMLSelectElement;
  select.value = 'CLOSED';
  select.dispatchEvent(new Event('change'));
  ctl.expectOne('/api/v1/matters/m1/closing-check').flush(env({ items: result, ready: false }));
  f.detectChanges();
  return { f, ctl, el };
}

describe('Closing a matter', () => {
  beforeEach(() => { HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); }; });

  it('lists what is still open, with money in francs', () => {
    const { el } = chooseClose(items);
    const text = el.textContent as string;
    expect(text).toContain('Still open on this matter');
    expect(text).toContain('Tasks not done: 2');
    expect(text).toContain('Invoices with a balance to pay (RWF): 118,000');
  });

  it('does not send the close until the person ticks the confirmation', () => {
    const { f, ctl, el } = chooseClose(items);
    (el.querySelector('#st-r') as HTMLTextAreaElement).value = 'Done';
    (el.querySelector('#st-r') as HTMLTextAreaElement).dispatchEvent(new Event('input'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    f.detectChanges();
    expect(el.textContent).toContain('Tick the box to confirm');
    ctl.expectNone('/api/v1/matters/m1/status');
    (el.querySelector('#st-ack') as HTMLInputElement).click();
    f.detectChanges();
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = ctl.expectOne('/api/v1/matters/m1/status');
    expect(req.request.body.status).toBe('CLOSED');
    expect(req.request.body.acknowledgeOpenItems).toBe(true);
    req.flush(env({ ...matter, status: 'CLOSED' }));
    ctl.verify();
  });

  it('shows nothing extra and closes directly when nothing is open', () => {
    const { f, ctl, el } = chooseClose([]);
    expect(el.textContent).not.toContain('Still open on this matter');
    (el.querySelector('#st-r') as HTMLTextAreaElement).value = 'Done';
    (el.querySelector('#st-r') as HTMLTextAreaElement).dispatchEvent(new Event('input'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    f.detectChanges();
    const req = ctl.expectOne('/api/v1/matters/m1/status');
    expect(req.request.body.acknowledgeOpenItems).toBe(false);
    req.flush(env({ ...matter, status: 'CLOSED' }));
    ctl.verify();
  });
});

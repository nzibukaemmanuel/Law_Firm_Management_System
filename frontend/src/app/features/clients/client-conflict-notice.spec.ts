import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ClientForm } from './client-form';

describe('ClientForm conflict look-up', () => {
  let ctl: HttpTestingController;
  beforeEach(() => {
    HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    ctl = TestBed.inject(HttpTestingController);
  });
  afterEach(() => ctl.verify());

  function type(el: HTMLElement, id: string, value: string): void {
    const i = el.querySelector('#' + id) as HTMLInputElement;
    i.value = value; i.dispatchEvent(new Event('input'));
  }

  it('warns when the name resembles a party on a matter', () => {
    const f = TestBed.createComponent(ClientForm);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    type(el, 'cf-first', 'Jean'); type(el, 'cf-last', 'Habimana');
    (el.querySelector('#cf-last') as HTMLInputElement).dispatchEvent(new Event('blur'));
    ctl.expectOne('/api/v1/conflicts/checks/quick?name=Jean%20Habimana').flush({ success: true, timestamp: 'x', data: [
      { entityType: 'MATTER_PARTY', matchedName: 'Jean Habimana', clientReference: 'CL-2026-00001', matterReference: 'MT-2026-00009', score: 1 }] });
    f.detectChanges();
    const note = el.querySelector('[data-testid="conflict-notice"]')?.textContent ?? '';
    expect(note).toContain('conflict check');
    expect(note).toContain('party on a matter');
    expect(note).toContain('MT-2026-00009');
  });

  it('shows nothing when there is no match, and stays quiet when the look-up is not allowed', () => {
    const f = TestBed.createComponent(ClientForm);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    type(el, 'cf-first', 'Unique'); type(el, 'cf-last', 'Person');
    (el.querySelector('#cf-last') as HTMLInputElement).dispatchEvent(new Event('blur'));
    ctl.expectOne((r) => r.url.includes('/conflicts/checks/quick')).flush({ success: false, error: { code: 'FORBIDDEN', message: 'no' } }, { status: 403, statusText: 'Forbidden' });
    f.detectChanges();
    expect(el.querySelector('[data-testid="conflict-notice"]')).toBeNull();
  });

  it('does not look anything up when editing an existing client', () => {
    const f = TestBed.createComponent(ClientForm);
    f.componentRef.setInput('client', { id: 'c1', type: 'INDIVIDUAL', firstName: 'Ann', lastName: 'Uwase', country: 'Rwanda', status: 'ACTIVE' });
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    (el.querySelector('#cf-last') as HTMLInputElement).dispatchEvent(new Event('blur'));
    ctl.expectNone(() => true);
  });
});

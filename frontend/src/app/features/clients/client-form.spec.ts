import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { ClientForm } from './client-form';

describe('ClientForm', () => {
  let ctl: HttpTestingController;
  beforeEach(() => {
    HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    ctl = TestBed.inject(HttpTestingController);
  });
  afterEach(() => ctl.verify());

  function fill(el: HTMLElement, first: string, last: string): void {
    for (const [id, v] of [['cf-first', first], ['cf-last', last]]) {
      const i = el.querySelector('#' + id) as HTMLInputElement;
      i.value = v;
      i.dispatchEvent(new Event('input'));
    }
  }

  it('does not call the API until required names are given', () => {
    const f = TestBed.createComponent(ClientForm);
    f.detectChanges();
    (f.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('First and last name are required');
    ctl.expectNone(() => true);
  });

  it('shows matching clients on a duplicate warning and lets the user confirm explicitly', () => {
    const f = TestBed.createComponent(ClientForm);
    f.detectChanges();
    fill(f.nativeElement, 'Jean', 'Habimana');
    (f.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const first = ctl.expectOne('/api/v1/clients?confirmDuplicate=false');
    expect(first.request.body.firstName).toBe('Jean');
    first.flush({ success: false, timestamp: 'x', error: { code: 'DUPLICATE_SUSPECTED', message: 'dup',
      details: [{ id: '1', reference: 'CL-2026-00001', displayName: 'Jean Habimana', status: 'ACTIVE', reasons: ['Same national ID'] }] } },
      { status: 409, statusText: 'Conflict' });
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('CL-2026-00001');
    expect(f.nativeElement.textContent).toContain('Save anyway');

    const saved: unknown[] = [];
    f.componentInstance.saved.subscribe((d) => saved.push(d));
    const anyway = [...f.nativeElement.querySelectorAll('button')].find((b: HTMLButtonElement) => b.textContent?.includes('Save anyway')) as HTMLButtonElement;
    anyway.click();
    ctl.expectOne('/api/v1/clients?confirmDuplicate=true').flush({ success: true, timestamp: 'x', data: { id: '2', reference: 'CL-2026-00002' } });
    expect(saved.length).toBe(1);
  });
});

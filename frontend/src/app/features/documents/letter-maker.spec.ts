import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { LetterMaker } from './letter-maker';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const templates = [{ id: 't1', name: 'Engagement letter', description: null }];

function open() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(LetterMaker);
  f.componentRef.setInput('matterId', 'm1');
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectNone('/api/v1/letter-templates');
  (f.nativeElement as HTMLElement).querySelector('button')!.click();
  ctl.expectOne('/api/v1/letter-templates').flush(env(templates));
  f.detectChanges();
  return { f, ctl };
}

function choose(f: ReturnType<typeof open>['f'], id: string) {
  const sel = document.body.querySelector('#lm-t') as HTMLSelectElement;
  sel.value = id;
  sel.dispatchEvent(new Event('change'));
  f.detectChanges();
}

describe('LetterMaker', () => {
  beforeEach(() => { HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); }; });

  it('loads the templates only when opened and shows the filled-in text before saving', () => {
    const { f, ctl } = open();
    expect(document.body.textContent).toContain('Engagement letter');
    expect((Array.from(document.body.querySelectorAll('button')).find((b) => b.textContent!.includes('Save as PDF')) as HTMLButtonElement).disabled).toBe(true);
    choose(f, 't1');
    const req = ctl.expectOne('/api/v1/matters/m1/letters/preview');
    expect(req.request.body.templateId).toBe('t1');
    req.flush(env({ title: 'Engagement letter - MT-1', text: 'Dear Acme Ltd,', missing: ['matter.caseNumber'] }));
    f.detectChanges();
    expect(document.body.querySelector('[aria-label="Letter preview"]')!.textContent).toContain('Dear Acme Ltd,');
    expect(document.body.textContent).toContain('matter.caseNumber');
    ctl.verify();
  });

  it('saves the letter and tells the page so it can refresh the list', () => {
    const { f, ctl } = open();
    let created = 0;
    f.componentInstance.created.subscribe(() => created++);
    choose(f, 't1');
    ctl.expectOne('/api/v1/matters/m1/letters/preview').flush(env({ title: 'T', text: 'Hello', missing: [] }));
    f.detectChanges();
    (Array.from(document.body.querySelectorAll('button')).find((b) => b.textContent!.includes('Save as PDF')) as HTMLButtonElement).click();
    const req = ctl.expectOne('/api/v1/matters/m1/letters');
    expect(req.request.body.templateId).toBe('t1');
    req.flush(env({ id: 'd1' }));
    expect(created).toBe(1);
    ctl.verify();
  });

  it('says so when there are no templates yet', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const f = TestBed.createComponent(LetterMaker);
    f.componentRef.setInput('matterId', 'm1');
    const ctl = TestBed.inject(HttpTestingController);
    f.detectChanges();
    (f.nativeElement as HTMLElement).querySelector('button')!.click();
    ctl.expectOne('/api/v1/letter-templates').flush(env([]));
    f.detectChanges();
    expect(document.body.textContent).toContain('No letter templates yet');
  });
});

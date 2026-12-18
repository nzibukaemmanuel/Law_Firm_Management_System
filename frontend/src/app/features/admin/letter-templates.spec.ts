import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { LetterTemplates } from './letter-templates';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const tpl = { id: 't1', name: 'Engagement letter', description: 'First letter to a client', body: 'Dear {{client.name}},', active: true, updatedAt: '2026-12-18T08:00:00Z' };

function open() {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(LetterTemplates);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne('/api/v1/letter-templates/manage').flush(env([tpl, { ...tpl, id: 't2', name: 'Old letter', active: false }]));
  ctl.expectOne('/api/v1/letter-templates/placeholders').flush(env([{ key: 'client.name', label: 'Client name' }, { key: 'today', label: 'Today' }]));
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}

describe('LetterTemplates', () => {
  beforeEach(() => { HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); }; });

  it('lists the templates with their on or off status', () => {
    const { el } = open();
    expect(el.textContent).toContain('Engagement letter');
    expect(el.textContent).toContain('Old letter');
    expect(Array.from(el.querySelectorAll('tbody td span')).map((s) => s.textContent!.trim())).toEqual(['On', 'Off']);
  });

  it('inserts a blank into the text and saves a new template', () => {
    const { f, ctl, el } = open();
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent!.trim() === 'New template') as HTMLButtonElement).click();
    f.detectChanges();
    const body = document.body;
    const set = (id: string, v: string) => { const i = body.querySelector(id) as HTMLInputElement; i.value = v; i.dispatchEvent(new Event('input')); };
    set('#lt-name', 'Reminder');
    set('#lt-body', 'Dear ');
    (Array.from(body.querySelectorAll('[aria-label="Blanks you can use"] button')).find((b) => b.textContent!.includes('client.name')) as HTMLButtonElement).click();
    f.detectChanges();
    expect((body.querySelector('#lt-body') as HTMLTextAreaElement).value).toBe('Dear {{client.name}}');
    (body.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const req = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/letter-templates');
    expect(req.request.body).toEqual({ name: 'Reminder', description: null, body: 'Dear {{client.name}}', active: true });
    req.flush(env({ ...tpl, id: 't3' }));
    ctl.expectOne('/api/v1/letter-templates/manage').flush(env([tpl]));
    f.detectChanges();
    expect(el.textContent).toContain('Template saved.');
  });

  it('shows the server message when a placeholder is not known', () => {
    const { f, ctl, el } = open();
    (Array.from(el.querySelectorAll('button')).find((b) => b.textContent!.trim() === 'Edit') as HTMLButtonElement).click();
    f.detectChanges();
    (document.body.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    ctl.expectOne('/api/v1/letter-templates/t1').flush({ error: { code: 'UNKNOWN_PLACEHOLDER', message: 'These placeholders are not known: {{foo}}' } }, { status: 400, statusText: 'Bad Request' });
    f.detectChanges();
    expect(document.body.querySelector('[role=alert]')).not.toBeNull();
  });
});

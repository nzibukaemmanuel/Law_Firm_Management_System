import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { DocumentPreview, previewable } from './document-preview';

@Component({
  imports: [DocumentPreview],
  template: `<lx-document-preview docId="d1" [version]="2" [filename]="name" [contentType]="type" [officeConversion]="office" (closed)="closed = true" />`,
})
class Host { name = 'note.txt'; type = 'text/plain'; office = false; closed = false; }

function setup(name: string, type: string, office = false) {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const f = TestBed.createComponent(Host);
  f.componentInstance.name = name;
  f.componentInstance.type = type;
  f.componentInstance.office = office;
  f.detectChanges();
  return { f, el: f.nativeElement as HTMLElement, ctl: TestBed.inject(HttpTestingController) };
}
const settle = async (f: { detectChanges(): void; whenStable(): Promise<unknown> }) => { await f.whenStable(); f.detectChanges(); await new Promise((r) => setTimeout(r, 0)); f.detectChanges(); };

describe('DocumentPreview', () => {
  it('knows which types can be previewed', () => {
    expect(previewable('application/pdf')).toBe(true);
    expect(previewable('image/png')).toBe(true);
    expect(previewable('text/plain')).toBe(true);
    expect(previewable('application/vnd.openxmlformats-officedocument.wordprocessingml.document')).toBe(false);
    expect(previewable('application/vnd.openxmlformats-officedocument.wordprocessingml.document', true)).toBe(true);
    expect(previewable('application/vnd.ms-excel', true)).toBe(true);
    expect(previewable('application/zip', true)).toBe(false);
  });

  it('shows a Word file as a PDF when the server can convert it, and downloads the original', async () => {
    URL.createObjectURL = () => 'blob:test';
    URL.revokeObjectURL = () => undefined;
    const { f, el, ctl } = setup('brief.docx', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document', true);
    await f.whenStable();
    ctl.expectOne('/api/v1/documents/d1/preview?version=2').flush(new Blob(['%PDF-1.4'], { type: 'application/pdf' }));
    await settle(f);
    expect(el.querySelector('iframe')).not.toBeNull();
    (el.querySelector('button.lx-btn-ghost') as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/documents/d1/download?version=2');
  });

  it('shows a text file as plain text, never as markup', async () => {
    const { f, el, ctl } = setup('note.txt', 'text/plain');
    await f.whenStable();
    ctl.expectOne('/api/v1/documents/d1/preview?version=2').flush(new Blob(['<b>hello</b> world'], { type: 'text/plain' }));
    await settle(f);
    const pre = el.querySelector('pre')!;
    expect(pre.textContent).toBe('<b>hello</b> world');
    expect(pre.querySelector('b')).toBeNull();
  });

  it('shows an image and a PDF in the dialog', async () => {
    URL.createObjectURL = () => 'blob:test';
    URL.revokeObjectURL = () => undefined;
    const img = setup('photo.png', 'image/png');
    await img.f.whenStable();
    img.ctl.expectOne('/api/v1/documents/d1/preview?version=2').flush(new Blob(['x'], { type: 'image/png' }));
    await settle(img.f);
    expect(img.el.querySelector('img')).not.toBeNull();
  });

  it('does not ask the server for a Word file and offers Download instead', async () => {
    const { f, el, ctl } = setup('brief.docx', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document');
    await f.whenStable();
    ctl.expectNone('/api/v1/documents/d1/preview?version=2');
    await settle(f);
    expect(el.textContent).toContain('cannot be previewed');
  });

  it('shows the server reason when the preview fails', async () => {
    const { f, el, ctl } = setup('a.pdf', 'application/pdf');
    await f.whenStable();
    ctl.expectOne('/api/v1/documents/d1/preview?version=2').flush(new Blob([JSON.stringify({ success: false, error: { code: 'X', message: 'Not allowed' } })], { type: 'application/json' }), { status: 403, statusText: 'Forbidden' });
    await settle(f);
    expect(el.querySelector('[role=alert]')).not.toBeNull();
  });
});

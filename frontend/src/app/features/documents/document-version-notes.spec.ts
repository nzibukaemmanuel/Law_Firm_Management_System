import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../../core/auth/auth.service';
import { DocDetail } from '../../core/legal-models';
import { DocumentsPanel } from './documents-panel';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const ver = (n: number, comment?: string) => ({ versionNo: n, filename: 'a.pdf', contentType: 'application/pdf', sizeBytes: 10, sha256: 'x', comment, uploadedBy: 'Jane', uploadedAt: '2026-12-01T08:00:00Z' });
const detail = (current: number, canWrite = true): DocDetail => ({ id: 'd1', title: 'Contract', matterReference: 'M-1', confidentiality: 'INTERNAL', status: 'ACTIVE', currentVersionNo: current,
  sharedWithClient: false, createdBy: 'Jane', createdAt: 'x', updatedAt: 'x', versions: [ver(1), ver(2, 'Edited')], grantedUserIds: [], access: { canWrite, canManagePermissions: false, canShare: false } });

function setup() {
  HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), { provide: AuthService, useValue: { hasAny: () => true } }] });
  const f = TestBed.createComponent(DocumentsPanel);
  const ctl = TestBed.inject(HttpTestingController);
  f.detectChanges();
  ctl.expectOne((r) => r.url.includes('/documents?')).flush(env({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 }));
  ctl.expectOne((r) => r.url.endsWith('/documents/preview-options')).flush(env({ officeConversion: false }));
  ctl.expectOne((r) => r.url.endsWith('/document-categories')).flush(env([]));
  return { f, c: f.componentInstance as any, ctl, el: f.nativeElement as HTMLElement };
}

describe('Document version notes', () => {
  it('sends the change note with a new version and clears it', () => {
    const { c, ctl } = setup();
    c.detail.set(detail(2));
    c.changeNote.set('Fixed clause 4');
    const input = document.createElement('input');
    input.type = 'file';
    Object.defineProperty(input, 'files', { value: [new File(['x'], 'a.pdf', { type: 'application/pdf' })] });
    c.newVersion('d1', { target: input } as unknown as Event);
    const req = ctl.expectOne((r) => r.url.endsWith('/documents/d1/versions'));
    expect((req.request.body as FormData).get('comment')).toBe('Fixed clause 4');
    req.flush(env(detail(3)));
    ctl.expectOne((r) => r.url.includes('/documents?')).flush(env({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 }));
    expect(c.changeNote()).toBe('');
  });

  it('tells the user when the file is identical to the current version', () => {
    const { c, ctl } = setup();
    c.detail.set(detail(2));
    const input = document.createElement('input');
    Object.defineProperty(input, 'files', { value: [new File(['x'], 'a.pdf')] });
    c.newVersion('d1', { target: input } as unknown as Event);
    ctl.expectOne((r) => r.url.endsWith('/documents/d1/versions')).flush({ success: false, error: { code: 'CONFLICT', message: 'This file is identical to the current version (v2), so no new version was added' } }, { status: 409, statusText: 'Conflict' });
    expect(c.formError()).toContain('identical');
  });
});

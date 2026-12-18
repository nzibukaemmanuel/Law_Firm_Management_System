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

describe('Document versions', () => {
  it('offers Restore only for an older version, and only to someone who can write', () => {
    const { c } = setup();
    expect(c.versionActions('application/pdf', true).map((a: { id: string }) => a.id)).toContain('restore');
    expect(c.versionActions('application/pdf', false).map((a: { id: string }) => a.id)).not.toContain('restore');
    expect(c.versionActions('application/pdf').map((a: { id: string }) => a.id)).toEqual(['view', 'download']);
  });

  it('marks the current version and asks for confirmation before restoring', () => {
    const { f, c, el } = setup();
    c.detail.set(detail(2));
    f.detectChanges();
    expect(el.textContent).toContain('Current');
    c.onVersion('d1', ver(1), 'restore');
    f.detectChanges();
    expect(el.textContent).toContain('Version 1 becomes the newest version');
    expect(el.textContent).toContain('Nothing is deleted');
  });

  it('restores with the reason given and shows the new history', () => {
    const { f, c, ctl, el } = setup();
    c.detail.set(detail(2));
    c.onVersion('d1', ver(1), 'restore');
    c.restoreNote.set('  Client preferred it  ');
    c.restore('d1', 1);
    const req = ctl.expectOne((r) => r.url.endsWith('/documents/d1/versions/1/restore'));
    expect(req.request.body).toEqual({ comment: 'Client preferred it' });
    req.flush(env({ ...detail(3), versions: [ver(1), ver(2), ver(3, 'Client preferred it')] }));
    ctl.expectOne((r) => r.url.includes('/documents?')).flush(env({ items: [], page: 0, size: 50, totalElements: 0, totalPages: 0 }));
    f.detectChanges();
    expect(c.restoring()).toBeNull();
    expect(el.textContent).toContain('Client preferred it');
    expect(el.textContent).toContain('Version 1 restored as the newest version.');
  });

  it('shows why a restore was refused', () => {
    const { c, ctl } = setup();
    c.detail.set(detail(2));
    c.restore('d1', 1);
    ctl.expectOne((r) => r.url.endsWith('/restore')).flush({ success: false, error: { code: 'FILE_QUARANTINED', message: 'That version was found to contain malware' } }, { status: 423, statusText: 'Locked' });
    expect(c.formError()).toContain('malware');
  });
});

import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { SignatureRequests } from './signature-requests';

describe('SignatureRequests', () => {
  it('lists requests with who accepted, and sends a new one for a chosen document', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(SignatureRequests);
    f.componentRef.setInput('clientId', 'c1');
    f.detectChanges();
    await Promise.resolve();
    http.expectOne((r) => r.url.endsWith('/clients/c1/signature-requests')).flush({ data: [{ id: 'r1', documentTitle: 'Lease', versionNo: 1, message: null, status: 'SIGNED', createdAt: '2026-12-01T10:00:00Z', signedName: 'Alice Uwase', signedAt: '2026-12-02T08:00:00Z', declineReason: null, sha256: 'abcdef0123456789' }] });
    http.expectOne((r) => r.url.endsWith('/signature-requests/candidates')).flush({ data: [{ id: 'd1', title: 'Contract', matterReference: 'MT-1' }] });
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    expect(el.textContent).toContain('accepted by Alice Uwase');
    expect(el.textContent).toContain('abcdef012345');

    const select = el.querySelector('select') as HTMLSelectElement;
    select.value = 'd1';
    select.dispatchEvent(new Event('change'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const post = http.expectOne((r) => r.method === 'POST' && r.url.endsWith('/clients/c1/signature-requests'));
    expect(post.request.body.documentId).toBe('d1');
  });
});

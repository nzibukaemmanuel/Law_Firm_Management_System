import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Quarantine } from './quarantine';

const file = { versionId: 'v1', documentId: 'd1', title: 'Contract', versionNo: 1, filename: 'a.pdf', signature: 'Eicar', quarantinedAt: '2026-12-14T10:00:00Z' };

describe('Quarantine page', () => {
  beforeEach(() => {
    HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  });

  it('lists quarantined files and releases one with a reason', () => {
    const fixture = TestBed.createComponent(Quarantine);
    const http = TestBed.inject(HttpTestingController);
    fixture.detectChanges();
    http.expectOne((r) => r.url.endsWith('/document-quarantine')).flush({ success: true, data: [file] });
    fixture.detectChanges();
    expect(fixture.nativeElement.textContent).toContain('Contract');
    expect(fixture.nativeElement.textContent).toContain('Eicar');

    const c = fixture.componentInstance as any;
    c.open(file);
    c.release(file); // blocked: no reason yet
    http.expectNone((r) => r.url.includes('/release'));
    c.form.setValue({ reason: 'False positive confirmed' });
    c.release(file);
    const req = http.expectOne((r) => r.url.endsWith('/document-quarantine/v1/release'));
    expect(req.request.body).toEqual({ reason: 'False positive confirmed' });
    req.flush({ success: true, data: null });
    http.expectOne((r) => r.url.endsWith('/document-quarantine')).flush({ success: true, data: [] });
  });
});

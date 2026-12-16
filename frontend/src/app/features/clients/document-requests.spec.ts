import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { DocumentRequests } from './document-requests';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

@Component({ imports: [DocumentRequests], template: `<lx-document-requests clientId="c1" />` })
class Host {}

const settle = async (f: { detectChanges(): void; whenStable(): Promise<unknown> }) => { await f.whenStable(); f.detectChanges(); };

describe('DocumentRequests', () => {
  it('lists what was asked with its status, and asks for a new document', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    const ctl = TestBed.inject(HttpTestingController);
    const el = f.nativeElement as HTMLElement;
    await f.whenStable();
    ctl.expectOne('/api/v1/clients/c1/document-requests').flush(env([
      { id: 'r1', title: 'Title deed', description: null, dueDate: '2027-01-05', status: 'SUBMITTED', overdue: false, matterReference: null, requestedBy: 'Jane', createdAt: '2026-12-01T08:00:00Z' },
      { id: 'r2', title: 'Passport', description: null, dueDate: null, status: 'OPEN', overdue: true, matterReference: null, requestedBy: 'Jane', createdAt: '2026-11-01T08:00:00Z' }]));
    await settle(f);
    expect(el.textContent).toContain('Title deed');
    expect(el.textContent).toContain('Sent, needs review');
    expect(el.textContent).toContain('overdue');

    const title = el.querySelector<HTMLInputElement>('input[formControlName=title]')!;
    title.value = 'Land certificate'; title.dispatchEvent(new Event('input'));
    (el.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const post = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/clients/c1/document-requests');
    expect(post.request.body).toEqual({ title: 'Land certificate', description: null, dueDate: null });
  });

  it('will not send an empty request', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    const ctl = TestBed.inject(HttpTestingController);
    await f.whenStable();
    ctl.expectOne('/api/v1/clients/c1/document-requests').flush(env([]));
    await settle(f);
    (f.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    ctl.expectNone((r) => r.method === 'POST');
    await settle(f);
    expect(f.nativeElement.textContent).toContain('Say which document you need');
  });
});

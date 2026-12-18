import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { ApiService } from '../api.service';
import { downloadCsv } from './list-export';

describe('downloadCsv', () => {
  beforeEach(() => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    URL.createObjectURL = () => 'blob:x';
    URL.revokeObjectURL = () => undefined;
  });

  it('sends only the filters that are filled in and reports success', () => {
    const api = TestBed.inject(ApiService);
    const ctl = TestBed.inject(HttpTestingController);
    let result: string | null | undefined;
    downloadCsv(api, '/exports/clients.csv', { q: ' land ', type: '', status: 'ACTIVE' }, 'clients.csv', (e) => (result = e));
    const req = ctl.expectOne((r) => r.url.includes('/exports/clients.csv'));
    expect(req.request.url).toContain('q=land');
    expect(req.request.url).toContain('status=ACTIVE');
    expect(req.request.url).not.toContain('type=');
    req.flush(new Blob(['a']));
    expect(result).toBeNull();
  });

  it('reports why the download failed', () => {
    const api = TestBed.inject(ApiService);
    const ctl = TestBed.inject(HttpTestingController);
    let result: string | null | undefined;
    downloadCsv(api, '/exports/matters.csv', {}, 'm.csv', (e) => (result = e));
    const req = ctl.expectOne((r) => r.url.endsWith('/exports/matters.csv'));
    req.flush(new Blob(['x']), { status: 403, statusText: 'Forbidden' });
    expect(typeof result).toBe('string');
  });
});

import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { SystemService } from './core/system.service';

describe('SystemService', () => {
  it('unwraps the ApiResponse envelope from /api/v1/system/info', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    let result: unknown;
    TestBed.inject(SystemService).info().subscribe((r) => (result = r));
    http.expectOne('/api/v1/system/info').flush({
      success: true, timestamp: '2026-01-01T00:00:00Z',
      data: { name: 'lexora-backend', product: 'Lexora', tagline: 't', apiVersion: 'v1' },
    });
    expect(result).toEqual({ name: 'lexora-backend', product: 'Lexora', tagline: 't', apiVersion: 'v1' });
    http.verify();
  });
});
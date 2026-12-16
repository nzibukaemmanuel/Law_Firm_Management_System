import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { describe, expect, it } from 'vitest';
import { FeedbackSummary } from './feedback-summary';

describe('FeedbackSummary', () => {
  it('shows the average and the comments', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const http = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(FeedbackSummary);
    http.expectOne((r) => r.url.endsWith('/portal-requests/feedback')).flush({ data: { answered: 2, average: 4.5, skipped: 1, recent: [{ matterId: 'm1', reference: 'MT-1', clientName: 'Acme', rating: 5, comment: 'Excellent', at: '2026-12-01T10:00:00Z' }] } });
    f.detectChanges();
    const text = (f.nativeElement as HTMLElement).textContent!;
    expect(text).toContain('4.5');
    expect(text).toContain('Excellent');
    expect(text).toContain('Acme');
  });
});

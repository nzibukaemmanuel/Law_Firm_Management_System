import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { FirmProfile } from './firm-profile';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

describe('FirmProfile', () => {
  it('loads the details and saves changes', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const f = TestBed.createComponent(FirmProfile);
    f.detectChanges();
    const ctl = TestBed.inject(HttpTestingController);
    ctl.expectOne('/api/v1/admin/firm-profile').flush(env({ name: 'LEXORA', address: '', phone: '', email: '', vatNumber: '' }));
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const vat = el.querySelector<HTMLInputElement>('#fp-vat')!;
    vat.value = '123456789'; vat.dispatchEvent(new Event('input'));
    el.querySelector('form')!.dispatchEvent(new Event('submit'));
    const req = ctl.expectOne((r) => r.method === 'PUT' && r.url === '/api/v1/admin/firm-profile');
    expect(req.request.body).toMatchObject({ name: 'LEXORA', vatNumber: '123456789' });
    req.flush(env({ name: 'LEXORA', address: '', phone: '', email: '', vatNumber: '123456789' }));
    f.detectChanges();
    expect(el.textContent).toContain('Saved.');
  });
});

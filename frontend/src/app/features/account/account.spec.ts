import { TestBed } from '@angular/core/testing';
import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { provideRouter } from '@angular/router';
import { Account } from './account';

describe('Account MFA set-up', () => {
  it('draws a QR code for the authenticator link', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    const fixture = TestBed.createComponent(Account);
    fixture.detectChanges();
    (fixture.componentInstance as any).startMfa();
    TestBed.inject(HttpTestingController)
      .expectOne((r) => r.url.endsWith('/auth/mfa/setup'))
      .flush({ success: true, data: { secret: 'ABCDEFGH', otpauthUri: 'otpauth://totp/Lexora:a%40b.rw?secret=ABCDEFGH&issuer=Lexora' } });
    await vi.waitFor(() => expect((fixture.componentInstance as any).qr()).toMatch(/^data:image\/svg\+xml/));
    fixture.detectChanges();
    expect(fixture.nativeElement.querySelector('img[alt^="QR code"]')).toBeTruthy();
  });
});

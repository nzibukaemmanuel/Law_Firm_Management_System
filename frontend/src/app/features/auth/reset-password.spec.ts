import { TestBed } from '@angular/core/testing';
import { Router, provideRouter } from '@angular/router';
import { of } from 'rxjs';
import { vi } from 'vitest';
import { ApiService } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { ResetPassword } from './reset-password';

describe('ResetPassword', () => {
  const setup = (signedIn: boolean) => {
    const logout = vi.fn(() => of(undefined));
    const post = vi.fn(() => of({}));
    TestBed.configureTestingModule({
      providers: [
        provideRouter([]),
        { provide: AuthService, useValue: { isAuthenticated: () => signedIn, logout } },
        { provide: ApiService, useValue: { post } },
      ],
    });
    return { logout, post };
  };

  it('ends a session left in the browser, so an invited client never inherits it', () => {
    const { logout } = setup(true);
    TestBed.createComponent(ResetPassword);
    expect(logout).toHaveBeenCalledTimes(1);
  });

  it('leaves an anonymous browser alone', () => {
    const { logout } = setup(false);
    TestBed.createComponent(ResetPassword);
    expect(logout).not.toHaveBeenCalled();
  });

  it('signs out again after the password is set, then goes to the login page', () => {
    const { logout, post } = setup(false);
    const nav = vi.spyOn(TestBed.inject(Router), 'navigate').mockResolvedValue(true);
    const fixture = TestBed.createComponent(ResetPassword);
    fixture.componentRef.setInput('token', 'abc');
    const c = fixture.componentInstance as unknown as { form: { setValue(v: object): void }; submit(): void };
    c.form.setValue({ newPassword: 'Str0ng!Passw0rd#', confirm: 'Str0ng!Passw0rd#' });
    c.submit();
    expect(post).toHaveBeenCalled();
    expect(logout).toHaveBeenCalledTimes(1);
    expect(nav).toHaveBeenCalledWith(['/login'], { queryParams: { reset: 1 } });
  });
});

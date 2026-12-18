import { provideHttpClient } from '@angular/common/http';
import { provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { AuthService } from '../../core/auth/auth.service';
import { BillingPage } from './billing-page';

type Rules = { paymentDateProblem(paidOn: string, issuedOn: string | null): string | null; maxDate: string };

function page(): Rules {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([]),
    { provide: AuthService, useValue: { hasAny: () => true } }] });
  return TestBed.createComponent(BillingPage).componentInstance as unknown as Rules;
}

describe('Payment date rules on the billing page', () => {
  it('accepts today and any day since the invoice was issued', () => {
    const p = page();
    expect(p.paymentDateProblem(p.maxDate, '2020-01-01')).toBeNull();
  });

  it('refuses a future date', () => {
    const p = page();
    expect(p.paymentDateProblem('2999-01-01', '2020-01-01')).toContain('future');
  });

  it('refuses a date before the invoice was issued and says when it was', () => {
    const p = page();
    expect(p.paymentDateProblem('2020-01-01', '2020-02-01')).toContain('2020-02-01');
  });

  it('asks for a date when it is empty', () => {
    expect(page().paymentDateProblem('', null)).toContain('Enter the date');
  });
});

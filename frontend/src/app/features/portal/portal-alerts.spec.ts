import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { I18n } from '../../core/i18n/i18n';
import { PortalAlerts } from './portal-alerts';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

@Component({ imports: [PortalAlerts], template: `<lx-portal-alerts />` })
class Host {}

describe('PortalAlerts', () => {
  it('shows the four groups, saves the change with the screen language', async () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    TestBed.inject(I18n).set('rw');
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    const ctl = TestBed.inject(HttpTestingController);
    ctl.expectOne('/api/v1/portal/alert-preferences').flush(env({ messages: true, documents: true, appointments: true, invoices: true, language: 'en' }));
    await f.whenStable(); f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    const boxes = el.querySelectorAll<HTMLInputElement>('input[type=checkbox]');
    expect(boxes.length).toBe(4);
    boxes[3].click();
    (el.querySelector('button.lx-btn-primary') as HTMLButtonElement).click();
    const req = ctl.expectOne('/api/v1/portal/alert-preferences');
    expect(req.request.method).toBe('PUT');
    expect(req.request.body).toEqual({ messages: true, documents: true, appointments: true, invoices: false, language: 'rw' });
    req.flush(env(req.request.body));
    f.detectChanges();
    expect(el.textContent).toContain('Byabitswe');
    localStorage.removeItem('lexora.lang');
  });
});

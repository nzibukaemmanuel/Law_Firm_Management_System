import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { AuthService } from '../../core/auth/auth.service';
import { ClientComms } from './client-comms';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

@Component({ imports: [ClientComms], template: `<lx-client-comms clientId="c1" />` })
class Host {}

describe('Staff chat: seen by the client', () => {
  it('says whether each message the firm sent has been seen', async () => {
    HTMLDialogElement.prototype.showModal = function () { this.setAttribute('open', ''); };
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(),
      { provide: AuthService, useValue: { hasAny: (c: string[]) => c.includes('COMMUNICATION_SEND') } }] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    await f.whenStable();
    ctl.expectOne('/api/v1/clients/c1/messages').flush(env([
      { id: 'a', senderKind: 'STAFF', senderName: 'Jane', body: 'Please send the lease', createdAt: '2026-12-14T08:00:00Z', read: true, readAt: '2026-12-14T09:30:00Z' },
      { id: 'b', senderKind: 'STAFF', senderName: 'Jane', body: 'And the ID', createdAt: '2026-12-15T08:00:00Z', read: false, readAt: null },
      { id: 'c', senderKind: 'CLIENT', senderName: 'Client', body: 'Here it is', createdAt: '2026-12-15T09:00:00Z', read: false, readAt: null },
    ]));
    ctl.expectOne('/api/v1/clients/c1/communications').flush(env([]));
    f.detectChanges();
    [...f.nativeElement.querySelectorAll('button')].find((x: HTMLButtonElement) => x.textContent!.includes('Open chat'))!.click();
    f.detectChanges();
    const marks = Array.from((f.nativeElement as HTMLElement).querySelectorAll('[data-testid="seen"]')).map((e) => e.textContent?.replace(/\s+/g, ' ').trim());
    expect(marks.length).toBe(2); // none under the client's own message
    expect(marks[0]).toContain('Seen by the client');
    expect(marks[1]).toBe('Not seen yet');
  });
});

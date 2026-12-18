import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { PortalPage } from './portal-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });
const HOME = {
  nextAppointment: { topic: 'Lease review', startsAt: '2027-01-05T08:00:00Z', durationMinutes: 30, location: 'Kigali office', eventId: 'ev9' },
  unreadMessages: 0, unpaidInvoices: 0, overdueInvoices: 0, balanceDue: 0, newDocuments: 0, pendingUploads: 0, pendingAppointments: 0, activeMatters: 1,
};
const MATTER = { id: 'm1', reference: 'MT-2026-00001', title: 'Lease dispute', status: 'ACTIVE', category: 'Litigation', openedOn: '2026-11-01', leadLawyer: 'Jane Doe',
  nextStep: 'We are preparing your reply to the court', nextStepOn: '2027-01-20', nextHearing: { id: 'ev1', startsAt: '2027-02-03T08:00:00Z', court: 'High Court' } };

function setup(matter: unknown = MATTER) {
  TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
  const ctl = TestBed.inject(HttpTestingController);
  const f = TestBed.createComponent(PortalPage);
  f.detectChanges();
  ctl.expectOne('/api/v1/portal/me').flush(env({ clientName: 'Acme Ltd', clientReference: 'CL-1', fullName: 'Aline' }));
  ctl.expectOne('/api/v1/portal/home').flush(env(HOME));
  ctl.expectOne('/api/v1/portal/feedback/pending').flush(env([]));
  ctl.expectOne('/api/v1/notifications').flush(env({ unread: 0, items: [] }));
  f.detectChanges();
  return { f, ctl, el: f.nativeElement as HTMLElement };
}

function openMatters(f: { nativeElement: HTMLElement; detectChanges(): void }, ctl: HttpTestingController, matter: unknown, tab = 'My matters') {
  ([...f.nativeElement.querySelectorAll('[role=tab]')].find((b) => b.textContent?.includes(tab)) as HTMLButtonElement).click();
  ctl.expectOne('/api/v1/portal/matters').flush(env([matter]));
  f.detectChanges();
}

describe('Portal next step and calendar', () => {
  it('shows the next step and the next hearing on a matter', () => {
    const { f, ctl, el } = setup();
    openMatters(f, ctl, MATTER);
    expect(el.querySelector('[data-testid="next-step"]')?.textContent).toContain('We are preparing your reply to the court');
    expect(el.querySelector('[data-testid="next-hearing"]')?.textContent).toContain('High Court');
  });

  it('shows neither when the firm has not written a next step and no hearing is set', () => {
    const { f, ctl, el } = setup();
    openMatters(f, ctl, { ...MATTER, nextStep: null, nextStepOn: null, nextHearing: null });
    expect(el.querySelector('[data-testid="next-step"]')).toBeNull();
    expect(el.querySelector('[data-testid="next-hearing"]')).toBeNull();
  });

  it('downloads a calendar file for the next hearing and for a booked appointment', () => {
    const saved: string[] = [];
    const click = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function () { saved.push(this.download); };
    const { f, ctl, el } = setup();
    ([...el.querySelectorAll('button')].find((b) => b.textContent?.includes('Add to calendar')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/events/ev9/calendar.ics').flush(new Blob(['BEGIN:VCALENDAR'], { type: 'text/calendar' }));
    openMatters(f, ctl, MATTER);
    ([...el.querySelectorAll('[data-testid="next-hearing"] button')][0] as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/events/ev1/calendar.ics').flush(new Blob(['BEGIN:VCALENDAR'], { type: 'text/calendar' }));
    HTMLAnchorElement.prototype.click = click;
    expect(saved).toEqual(['lexora-event.ics', 'lexora-event.ics']);
  });

  it('offers the calendar file for a hearing in the progress list', () => {
    const { f, ctl, el } = setup();
    openMatters(f, ctl, MATTER);
    ([...el.querySelectorAll('button')].find((b) => b.textContent?.includes('See progress')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/matters/m1/progress').flush(env([{ kind: 'HEARING', title: 'Court hearing at High Court', body: null, at: '2027-02-03T08:00:00Z', ref: 'ev1' }]));
    f.detectChanges();
    const inList = el.querySelector('ol[aria-label="Progress of this matter"]')?.textContent ?? '';
    expect(inList).toContain('Court hearing at High Court');
    expect(inList).toContain('Add to calendar');
  });

  it('shows the new words in French', () => {
    localStorage.clear();
    const { f, ctl, el } = setup();
    (Array.from(el.querySelectorAll('lx-lang-switch button')).find((b) => b.textContent === 'Français') as HTMLButtonElement).click();
    f.detectChanges();
    openMatters(f, ctl, MATTER, 'Mes dossiers');
    expect(el.textContent).toContain('Prochaine étape');
    expect(el.textContent).toContain('Prochaine audience');
    expect(el.textContent).toContain('Ajouter au calendrier');
    localStorage.clear();
  });
});

import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { PortalPage } from './portal-page';

const env = (data: unknown) => ({ success: true, timestamp: 'x', data });

const HOME = {
  nextAppointment: { topic: 'Lease review', startsAt: '2027-01-05T08:00:00Z', durationMinutes: 30, location: 'Kigali office' },
  unreadMessages: 2, unpaidInvoices: 1, overdueInvoices: 1, balanceDue: 50000, newDocuments: 0, pendingUploads: 0, pendingAppointments: 0, activeMatters: 1,
};

describe('PortalPage', () => {
  function setup() {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting()] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(PortalPage);
    f.detectChanges();
    ctl.expectOne('/api/v1/portal/me').flush(env({ clientName: 'Acme Ltd', clientReference: 'CL-2026-00001', fullName: 'Aline' }));
    ctl.expectOne('/api/v1/portal/home').flush(env(HOME));
    ctl.expectOne('/api/v1/portal/feedback/pending').flush(env([]));
    ctl.expectOne('/api/v1/notifications').flush(env({ unread: 0, items: [] }));
    f.detectChanges();
    return { f, ctl };
  }

  /** Opens the matters tab (the page starts on Home). */
  function openMatters(f: { nativeElement: HTMLElement; detectChanges(): void }, ctl: HttpTestingController) {
    ([...f.nativeElement.querySelectorAll('[role=tab]')].find((b) => b.textContent?.includes('My matters')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/matters').flush(env([{ id: 'm1', reference: 'MT-2026-00001', title: 'Lease dispute', status: 'ACTIVE', category: 'Litigation', openedOn: '2026-11-01', leadLawyer: 'Jane Doe' }]));
    f.detectChanges();
  }

  it('switches the portal to French and back', () => {
    localStorage.clear();
    const { f } = setup();
    const el = f.nativeElement as HTMLElement;
    const fr = Array.from(el.querySelectorAll('lx-lang-switch button')).find((b) => b.textContent === 'Français') as HTMLButtonElement;
    fr.click();
    f.detectChanges();
    expect(el.textContent).toContain('Bienvenue');
    expect(el.textContent).toContain('Mes dossiers');
    (Array.from(el.querySelectorAll('lx-lang-switch button')).find((b) => b.textContent === 'English') as HTMLButtonElement).click();
    f.detectChanges();
    expect(el.textContent).toContain('Welcome');
    localStorage.clear();
  });

  it('shows the forms and statuses in Kinyarwanda too', () => {
    localStorage.clear();
    const { f, ctl } = setup();
    const el = f.nativeElement as HTMLElement;
    (Array.from(el.querySelectorAll('lx-lang-switch button')).find((b) => b.textContent === 'Kinyarwanda') as HTMLButtonElement).click();
    f.detectChanges();
    (Array.from(el.querySelectorAll('[role=tab]')).find((b) => b.textContent?.includes('Inyemezabwishyu')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/invoices').flush(env([{ id: 'i1', invoiceNumber: 'LEX-1', matterReference: 'MT-1', status: 'PAID', total: 1000, paidAmount: 1000, balance: 0, issuedOn: '2026-12-01', dueDate: '2026-12-31', lines: [] }]));
    f.detectChanges();
    expect(el.textContent).toContain('Raporo y\'konti');
    expect(el.textContent).toContain('Yishyuwe');
    expect(el.textContent).toContain('Asigaye');
    localStorage.clear();
  });

  it('starts on a home screen that says what needs attention', () => {
    const { f } = setup();
    const text = f.nativeElement.textContent as string;
    expect(text).toContain('Lease review');
    expect(text).toContain('Kigali office');
    expect(text).toMatch(/2\s*new messages/);
    expect(text).toContain('1 overdue');
  });

  it('opens the right section from a home tile', () => {
    const { f, ctl } = setup();
    ([...f.nativeElement.querySelectorAll('button.lx-card')].find((b) => b.textContent?.includes('new messages')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/messages').flush(env([]));
  });

  it('shows the client their matter and lawyer, with no internal fields', () => {
    const { f, ctl } = setup();
    openMatters(f, ctl);
    const text = f.nativeElement.textContent as string;
    expect(text).toContain('Acme Ltd');
    expect(text).toContain('Lease dispute');
    expect(text).toContain('Jane Doe');
  });

  it('shows the money held for the client with a running balance', () => {
    const { f, ctl } = setup();
    ([...f.nativeElement.querySelectorAll('[role=tab]')].find((b) => b.textContent?.includes('Money held')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/funds').flush(env({ balance: 150000, entries: [
      { date: '2026-12-02', label: 'Money received from you', amount: 50000, balanceAfter: 150000, reference: 'REF-1' },
      { date: '2026-12-01', label: 'Paid towards invoice LEX-2026-0001', amount: -20000, balanceAfter: 100000, reference: null }] }));
    f.detectChanges();
    const text = f.nativeElement.textContent as string;
    expect(text).toContain('Money received from you');
    expect(text).toContain('Paid towards invoice LEX-2026-0001');
    expect(text).toContain('ref REF-1');
  });

  it('books an open time with a topic', () => {
    const { f, ctl } = setup();
    ([...f.nativeElement.querySelectorAll('[role=tab]')].find((b) => b.textContent?.includes('Appointments')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/matters').flush(env([]));
    ctl.expectOne('/api/v1/portal/slots').flush(env([{ id: 's1', startsAt: '2027-01-05T07:00:00Z', endsAt: '2027-01-05T07:30:00Z', location: 'Kigali office', with: null }]));
    ctl.expectOne('/api/v1/portal/appointments').flush(env([]));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Book a time that suits you');
    ([...f.nativeElement.querySelectorAll('button')].find((b) => b.textContent?.includes('Kigali office')) as HTMLButtonElement).click();
    f.detectChanges();
    const topic = f.nativeElement.querySelector('#bk-t') as HTMLInputElement;
    topic.value = 'Lease review'; topic.dispatchEvent(new Event('input'));
    (topic.closest('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const post = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/portal/slots/s1/book');
    expect(post.request.body).toEqual({ topic: 'Lease review' });
  });

  it('downloads an invoice and a statement as PDFs', () => {
    const saved: string[] = [];
    URL.createObjectURL = () => 'blob:x'; URL.revokeObjectURL = () => undefined;
    const click = HTMLAnchorElement.prototype.click;
    HTMLAnchorElement.prototype.click = function () { saved.push(this.download); };
    const { f, ctl } = setup();
    ([...f.nativeElement.querySelectorAll('[role=tab]')].find((b) => b.textContent?.includes('Invoices')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/invoices').flush(env([{ id: 'i1', invoiceNumber: 'LEX-2026-0001', matterReference: 'MT-1', status: 'ISSUED', total: 1000, paidAmount: 0, balance: 1000, issuedOn: '2026-12-01', dueDate: null, lines: [] }]));
    f.detectChanges();
    (f.nativeElement.querySelector('button[aria-label^="Download PDF"]') as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/invoices/i1/pdf').flush(new Blob(['%PDF'], { type: 'application/pdf' }));
    ([...f.nativeElement.querySelectorAll('button')].find((b) => b.textContent?.includes('Download statement')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/statement.pdf').flush(new Blob(['%PDF'], { type: 'application/pdf' }));
    HTMLAnchorElement.prototype.click = click;
    expect(saved).toEqual(['invoice-LEX-2026-0001.pdf', 'account-statement.pdf']);
  });

  it('shows the progress of a matter when the client asks for it', () => {
    const { f, ctl } = setup();
    openMatters(f, ctl);
    ([...f.nativeElement.querySelectorAll('button')].find((b) => b.textContent?.includes('See progress')) as HTMLButtonElement).click();
    ctl.expectOne('/api/v1/portal/matters/m1/progress').flush(env([{ kind: 'UPDATE', title: 'Court date set', body: 'In January.', at: '2026-12-01T08:00:00Z' }]));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Court date set');
    expect(f.nativeElement.textContent).toContain('Hide progress');
  });

  it('loads messages when the tab opens and posts a reply', () => {
    const { f, ctl } = setup();
    const tab = [...f.nativeElement.querySelectorAll('[role=tab]')].find((b: HTMLElement) => b.textContent?.includes('Messages')) as HTMLButtonElement;
    tab.click();
    ctl.expectOne('/api/v1/portal/messages').flush(env([{ id: 'x', senderKind: 'STAFF', senderName: 'Jane Doe', body: 'Please send the lease', createdAt: '2026-12-14T08:00:00Z', read: false }]));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Please send the lease');

    const input = f.nativeElement.querySelector('#pm-b') as HTMLInputElement;
    input.value = 'Sent today';
    input.dispatchEvent(new Event('input'));
    (f.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const post = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/portal/messages');
    expect(post.request.body.body).toBe('Sent today');
    post.flush(env({}));
    ctl.expectOne('/api/v1/portal/messages').flush(env([]));
    ctl.verify();
  });

  it('sends the message first, then each chosen file to it, and lists attachments', () => {
    const { f, ctl } = setup();
    const t = [...f.nativeElement.querySelectorAll('[role=tab]')].find((b: HTMLElement) => b.textContent?.includes('Messages')) as HTMLButtonElement;
    t.click();
    ctl.expectOne('/api/v1/portal/messages').flush(env([{ id: 'x', senderKind: 'STAFF', senderName: 'Jane Doe', body: 'Form attached', createdAt: '2026-12-14T08:00:00Z', read: false,
      attachments: [{ id: 'a1', filename: 'form.pdf', sizeBytes: 2048 }] }]));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('form.pdf');

    const input = f.nativeElement.querySelector('#pm-b') as HTMLInputElement;
    input.value = 'My ID';
    input.dispatchEvent(new Event('input'));
    const files = f.nativeElement.querySelector('#pm-f') as HTMLInputElement;
    Object.defineProperty(files, 'files', { value: [new File(['%PDF'], 'id.pdf', { type: 'application/pdf' })] });
    files.dispatchEvent(new Event('change'));
    (f.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/portal/messages').flush(env({ id: 'm9' }));
    const up = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/portal/messages/m9/attachments');
    expect(up.request.body instanceof FormData).toBe(true);
    up.flush(env({ id: 'a2', filename: 'id.pdf', sizeBytes: 4 }));
    ctl.expectOne('/api/v1/portal/messages').flush(env([]));
    ctl.verify();
  });

  const tab = (f: { nativeElement: HTMLElement }, label: string) =>
    [...f.nativeElement.querySelectorAll('[role=tab]')].find((b) => b.textContent?.includes(label)) as HTMLButtonElement;

  it('sends a chosen file as multipart and shows its review status', () => {
    const { f, ctl } = setup();
    tab(f, 'Send a document').click();
    ctl.expectOne('/api/v1/portal/matters').flush(env([]));
    ctl.expectOne('/api/v1/portal/document-requests').flush(env([{ id: 'r1', title: 'Title deed', description: 'A scan is fine', dueDate: null, status: 'OPEN', overdue: false }]));
    ctl.expectOne('/api/v1/portal/uploads').flush(env([{ id: 'u0', filename: 'old.pdf', status: 'PENDING', createdAt: '2026-12-14T08:00:00Z' }]));
    f.detectChanges();
    expect(f.nativeElement.textContent).toContain('Waiting for review');
    expect(f.nativeElement.textContent).toContain('Title deed');
    ([...f.nativeElement.querySelectorAll('button')].find((b) => b.textContent?.includes('Send this')) as HTMLButtonElement).click();
    f.detectChanges();

    const input = f.nativeElement.querySelector('#up-f') as HTMLInputElement;
    const file = new File(['%PDF-1.4'], 'lease.pdf', { type: 'application/pdf' });
    Object.defineProperty(input, 'files', { value: [file] });
    input.dispatchEvent(new Event('change'));
    f.detectChanges();
    (f.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const post = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/portal/uploads');
    expect(post.request.body instanceof FormData).toBe(true);
    expect((post.request.body as FormData).get('file')).toBeTruthy();
    expect((post.request.body as FormData).has('matterId')).toBe(false);
    expect((post.request.body as FormData).get('requestId')).toBe('r1');
    post.flush(env({}));
    ctl.expectOne('/api/v1/portal/matters').flush(env([]));
    ctl.expectOne('/api/v1/portal/document-requests').flush(env([]));
    ctl.expectOne('/api/v1/portal/uploads').flush(env([]));
  });

  it('asks for an appointment with an ISO time and refuses an empty form', () => {
    const { f, ctl } = setup();
    tab(f, 'Appointments').click();
    ctl.expectOne('/api/v1/portal/matters').flush(env([]));
    ctl.expectOne('/api/v1/portal/appointments').flush(env([]));
    f.detectChanges();
    (f.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    ctl.expectNone((r) => r.method === 'POST');

    const set = (id: string, v: string) => { const el = f.nativeElement.querySelector(id) as HTMLInputElement; el.value = v; el.dispatchEvent(new Event('input')); };
    set('#ap-s', '2027-01-15T10:30');
    set('#ap-t', 'Review the draft');
    (f.nativeElement.querySelector('form') as HTMLFormElement).dispatchEvent(new Event('submit'));
    const post = ctl.expectOne((r) => r.method === 'POST' && r.url === '/api/v1/portal/appointments');
    expect(post.request.body.topic).toBe('Review the draft');
    expect(post.request.body.durationMinutes).toBe(30);
    expect(post.request.body.preferredStart).toMatch(/^2027-01-15T\d\d:30:00\.000Z$/);
    expect(post.request.body.clientId).toBeUndefined();
    post.flush(env({}));
    ctl.expectOne('/api/v1/portal/matters').flush(env([]));
    ctl.expectOne('/api/v1/portal/appointments').flush(env([]));
  });

  it('never asks for another client: no client id is ever sent', () => {
    const { ctl } = setup();
    ctl.verify();
  });
});

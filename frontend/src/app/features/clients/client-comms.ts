import { DatePipe } from '@angular/common';
import { Component, computed, inject, input, signal } from '@angular/core';
import { FormBuilder, FormControl, ReactiveFormsModule, Validators } from '@angular/forms';
import { forkJoin } from 'rxjs';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { RowAction, RowMenu } from '../../core/ui/row-menu';
import { CHANNELS, CommunicationItem, MessageAttachment, MessageItem, PortalUserItem, pretty } from '../../core/legal-models';
import { Modal } from '../../core/ui/modal';
import { LxSelect } from '../../core/ui/lx-select';
import { DocumentRequests } from './document-requests';
import { SignatureRequests } from './signature-requests';

/** Staff view of a client's portal access, secure messages and communication log. */
@Component({
  selector: 'lx-client-comms',
  imports: [LxSelect, RowMenu, ReactiveFormsModule, DatePipe, Modal, DocumentRequests, SignatureRequests],
  template: `
    @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
    @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }
    @if (removing(); as r) {
      <lx-modal heading="Remove portal login" (closed)="removing.set(null)">
        <p class="text-sm">Remove the portal login for <strong>{{ r.fullName }}</strong> ({{ r.email }})? They have not used it yet. The email address becomes free to use again. This cannot be undone.</p>
        <div class="mt-5 flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="removing.set(null)">Cancel</button>
          <button class="lx-btn-primary" type="button" [disabled]="busy()" (click)="confirmRemove(r)">Remove</button></div>
      </lx-modal>
    }

    @if (erasing(); as e) {
      <lx-modal heading="Erase this portal login?" (closed)="erasing.set(null)">
        <p class="text-sm"><strong>{{ e.fullName }}</strong> ({{ e.email }}) will be anonymised and unlinked from this client, and the email address becomes free again. Their messages and the audit trail stay. This cannot be undone.</p>
        <p class="mt-2 text-sm text-navy/70">A second administrator may need to approve the request.</p>
        <label class="lx-label mt-3" for="er-reason">Reason</label>
        <input id="er-reason" class="lx-input" maxlength="500" [formControl]="eraseReason" />
        <div class="mt-5 flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="erasing.set(null)">Cancel</button>
          <button class="lx-btn-primary" type="button" [disabled]="busy() || !eraseReason.value.trim()" (click)="confirmErase(e)">Erase login</button></div>
      </lx-modal>
    }

    @if (canManage()) {
      <div class="lx-card mt-4">
        <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/70">Client portal access</h2>
        <ul class="mt-3 divide-y divide-navy/5 text-sm">
          @for (u of portalUsers(); track u.userId) {
            <li class="flex items-center justify-between py-2"><span>{{ u.fullName }} <span class="text-navy/70">{{ u.email }}</span> <span class="lx-badge-neutral">{{ pretty(u.status) }}</span></span>
              @if (portalActionsFor(u).length) { <lx-row-menu [actions]="portalActionsFor(u)" [label]="'Actions for ' + u.fullName" (selected)="onPortalAction(u, $event)" /> }</li>
          } @empty { <li class="py-2 text-navy/70">No portal users yet.</li> }
        </ul>
        <form [formGroup]="inviteForm" (ngSubmit)="invite()" class="mt-3 grid gap-2 sm:grid-cols-[1fr_1fr_auto]" novalidate>
          <div><label class="lx-label" for="pu-n">Full name</label><input id="pu-n" class="lx-input" formControlName="fullName" /></div>
          <div><label class="lx-label" for="pu-e">Email</label><input id="pu-e" type="email" class="lx-input" formControlName="email" /></div>
          <div class="self-end"><button class="lx-btn-primary" type="submit" [disabled]="busy()">Send invitation</button></div>
        </form>
        <p class="mt-2 text-xs text-navy/70">The client receives a link to set a password. They see only their own matters, shared documents and issued invoices.</p>
      </div>
    }

    <div class="lx-card mt-4 flex flex-wrap items-center justify-between gap-3">
      <div>
        <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/70">Secure messages</h2>
        <p class="mt-1 text-sm text-navy/70">{{ messages().length }} {{ messages().length === 1 ? 'message' : 'messages' }} in the client's portal thread.</p>
      </div>
      <button class="lx-btn-primary" type="button" (click)="openChat()">Open chat</button>
    </div>

    @if (chatOpen()) {
      <lx-modal heading="Chat with the client" (closed)="closeChat()">
        @if (error()) { <p class="mb-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
        <ul class="max-h-80 space-y-2 overflow-y-auto text-sm" aria-label="Messages">
          @for (m of messages(); track m.id) {
            <li [class]="m.senderKind === 'CLIENT' ? 'rounded-lg bg-soft p-3' : 'rounded-lg bg-navy/5 p-3'">
              <div class="flex items-start justify-between gap-2">
                <p><span class="font-medium">{{ m.senderName }}</span> <span class="ml-1 text-xs text-navy/70">{{ m.createdAt | date: 'medium' }} {{ m.matterReference }}</span></p>
                @if (canDeleteMessage() && deleting()?.id !== m.id) { <button class="text-xs text-danger hover:underline" type="button" (click)="startDelete(m)">Delete</button> }
              </div>
              <p class="mt-1 whitespace-pre-line">{{ m.body }}</p>
              @if (m.senderKind === 'STAFF') { <p class="mt-1 text-xs text-navy/70" data-testid="seen">@if (m.readAt) { Seen by the client - {{ m.readAt | date: 'medium' }} } @else { Not seen yet }</p> }
              @for (f of m.attachments ?? []; track f.id) {
                <button type="button" class="mt-1 block text-left text-xs text-slate underline" (click)="downloadAttachment(f)">{{ f.filename }} ({{ (f.sizeBytes / 1024).toFixed(0) }} KB)</button>
              }
              @if (deleting()?.id === m.id) {
                <div class="mt-2 rounded-lg border border-danger/30 bg-white p-3">
                  <p class="text-xs text-navy/70">This message is deleted for good. The audit trail keeps who deleted it, when and why, but not the text.</p>
                  <label class="lx-label mt-2" for="md-reason">Reason</label>
                  <input id="md-reason" class="lx-input" maxlength="500" [formControl]="deleteReason" />
                  <div class="mt-2 flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="deleting.set(null)">Cancel</button>
                    <button class="lx-btn-primary" type="button" [disabled]="busy() || !deleteReason.value.trim()" (click)="confirmDelete(m)">Delete message</button></div>
                </div>
              }
            </li>
          } @empty { <li class="text-navy/70">No messages.</li> }
        </ul>
        @if (canSend()) {
          <form [formGroup]="msgForm" (ngSubmit)="send()" class="mt-3 flex gap-2" novalidate>
            <label class="sr-only" for="ms-b">Message</label><input id="ms-b" class="lx-input flex-1" formControlName="body" placeholder="Write a message to the client" />
            <button class="lx-btn-primary" type="submit" [disabled]="busy()">Send</button>
          </form>
          <div class="mt-2"><label class="lx-label" for="ms-f">Attach files (optional, up to 5)</label>
            <input id="ms-f" type="file" multiple class="lx-input" (change)="pickAttachments($event)" /></div>
          <p class="mt-1 text-xs text-navy/70">Messages are visible to the client in their portal. Do not send anything you would not put in a letter.</p>
        }
        <div class="mt-4 flex justify-end"><button class="lx-btn-ghost" type="button" (click)="closeChat()">Close</button></div>
      </lx-modal>
    }

    @if (canManage()) { <lx-document-requests [clientId]="clientId()" /> <lx-signature-requests [clientId]="clientId()" /> }

    <div class="lx-card mt-4">
      <h2 class="text-sm font-semibold uppercase tracking-wide text-navy/70">Communication log</h2>
      <ul class="mt-3 divide-y divide-navy/5 text-sm">
        @for (c of comms(); track c.id) {
          <li class="py-2"><span class="font-medium">{{ pretty(c.channel) }}, {{ c.direction.toLowerCase() }}</span> <span class="text-xs text-navy/70">{{ c.occurredAt | date: 'medium' }} by {{ c.loggedBy }} {{ c.matterReference }}</span>
            <p>{{ c.summary }}</p></li>
        } @empty { <li class="py-2 text-navy/70">Nothing logged yet.</li> }
      </ul>
      @if (canSend()) {
        <form [formGroup]="logForm" (ngSubmit)="log()" class="mt-3 grid gap-2 sm:grid-cols-[8rem_8rem_1fr_auto]" novalidate>
          <div><label class="lx-label" for="cl-c">Channel</label><select id="cl-c" class="lx-input" formControlName="channel">@for (c of channels; track c) { <option [value]="c">{{ pretty(c) }}</option> }</select></div>
          <div><label class="lx-label" for="cl-d">Direction</label><select id="cl-d" class="lx-input" formControlName="direction"><option value="INBOUND">Inbound</option><option value="OUTBOUND">Outbound</option></select></div>
          <div><label class="lx-label" for="cl-s">Summary</label><input id="cl-s" class="lx-input" formControlName="summary" /></div>
          <div class="self-end"><button class="lx-btn-ghost" type="submit" [disabled]="busy()">Log</button></div>
        </form>
      }
    </div>
  `,
})
export class ClientComms {
  readonly clientId = input.required<string>();
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly channels = CHANNELS;
  protected readonly portalUsers = signal<PortalUserItem[]>([]);
  protected readonly messages = signal<MessageItem[]>([]);
  protected readonly comms = signal<CommunicationItem[]>([]);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly removing = signal<PortalUserItem | null>(null);
  protected readonly erasing = signal<PortalUserItem | null>(null);
  protected readonly eraseReason = new FormControl('', { nonNullable: true });
  protected readonly canErase = computed(() => this.auth.hasAny(['PORTAL_ERASE']));
  protected readonly chatOpen = signal(false);
  protected readonly deleting = signal<MessageItem | null>(null);
  protected readonly deleteReason = new FormControl('', { nonNullable: true });
  protected readonly canDeleteMessage = computed(() => this.auth.hasAny(['MESSAGE_DELETE']));
  protected readonly canManage = computed(() => this.auth.hasAny(['PORTAL_MANAGE']));
  protected readonly canSend = computed(() => this.auth.hasAny(['COMMUNICATION_SEND']));
  protected readonly inviteForm = this.fb.group({ fullName: ['', Validators.required], email: ['', [Validators.required, Validators.email]] });
  protected readonly msgForm = this.fb.group({ body: ['', [Validators.required, Validators.maxLength(4000)]] });
  protected readonly logForm = this.fb.group({ channel: ['CALL'], direction: ['INBOUND'], summary: ['', Validators.required] });

  constructor() { queueMicrotask(() => this.load()); }

  private base(): string { return `/clients/${this.clientId()}`; }
  private fail(e: unknown): void { this.busy.set(false); this.error.set(errorMessage(e)); }

  private load(): void {
    if (this.canManage()) this.api.get<PortalUserItem[]>(`${this.base()}/portal-users`).subscribe({ next: (u) => this.portalUsers.set(u), error: () => undefined });
    this.api.get<MessageItem[]>(`${this.base()}/messages`).subscribe({ next: (m) => this.messages.set(m), error: () => undefined });
    this.api.get<CommunicationItem[]>(`${this.base()}/communications`).subscribe({ next: (c) => this.comms.set(c), error: () => undefined });
  }

  protected invite(): void {
    if (this.inviteForm.invalid) { this.error.set('Enter the contact\'s name and a valid email.'); return; }
    this.busy.set(true);
    this.api.post(`${this.base()}/portal-users`, this.inviteForm.getRawValue()).subscribe({
      next: () => { this.busy.set(false); this.error.set(null); this.inviteForm.reset(); this.load(); }, error: (e) => this.fail(e),
    });
  }
  /** Someone who has not activated yet can be sent the invitation again; anyone can have access revoked. */
  protected portalActionsFor(u: PortalUserItem): RowAction[] {
    const list: RowAction[] = [];
    if (u.status === 'PENDING') {
      list.push({ id: 'resend', label: 'Resend invitation', icon: 'mail' });
      // never used: it can be deleted, which frees the email address
      list.push({ id: 'remove', label: 'Remove portal login', icon: 'trash', danger: true });
    } else if (u.status !== 'DISABLED') {
      list.push({ id: 'revoke', label: 'Revoke access', icon: 'ban', danger: true });
    }
    // a login that is not in use but appears in records cannot be deleted: erase (anonymise) it instead
    if (this.canErase() && (u.status === 'PENDING' || u.status === 'DISABLED')) list.push({ id: 'erase', label: 'Erase login', icon: 'trash', danger: true });
    return list;
  }

  protected onPortalAction(u: PortalUserItem, id: string): void {
    if (id === 'revoke') this.revoke(u);
    if (id === 'resend') this.resend(u);
    if (id === 'erase') { this.error.set(null); this.notice.set(null); this.eraseReason.setValue(''); this.erasing.set(u); }
    if (id === 'remove') { this.error.set(null); this.notice.set(null); this.removing.set(u); }
  }

  protected confirmRemove(u: PortalUserItem): void {
    this.busy.set(true);
    this.api.delete(`${this.base()}/portal-users/${u.userId}?permanent=true`).subscribe({
      next: () => { this.busy.set(false); this.removing.set(null); this.notice.set(`Removed the portal login for ${u.email}.`); this.load(); },
      error: (e) => { this.removing.set(null); this.fail(e); },
    });
  }

  protected confirmErase(u: PortalUserItem): void {
    this.busy.set(true);
    this.api.post<{ erased: boolean }>(`${this.base()}/portal-users/${u.userId}/erase`, { reason: this.eraseReason.value.trim() }).subscribe({
      next: (r) => {
        this.busy.set(false); this.erasing.set(null);
        this.notice.set(r?.erased ? 'Portal login erased.' : 'Erasure sent for approval. The login stays until a second administrator approves it.');
        this.load();
      },
      error: (e) => { this.erasing.set(null); this.fail(e); },
    });
  }

  protected resend(u: PortalUserItem): void {
    this.error.set(null);
    this.notice.set(null);
    this.api.post(`${this.base()}/portal-users/${u.userId}/invite`).subscribe({
      next: () => this.notice.set(`Invitation sent again to ${u.email}.`), error: (e) => this.fail(e),
    });
  }

  protected revoke(u: PortalUserItem): void {
    this.api.delete(`${this.base()}/portal-users/${u.userId}`).subscribe({ next: () => this.load(), error: (e) => this.fail(e) });
  }
  protected openChat(): void { this.error.set(null); this.chatOpen.set(true); }
  protected closeChat(): void { this.chatOpen.set(false); this.deleting.set(null); }
  protected startDelete(m: MessageItem): void { this.error.set(null); this.deleteReason.setValue(''); this.deleting.set(m); }
  protected confirmDelete(m: MessageItem): void {
    this.busy.set(true);
    this.api.post(`${this.base()}/messages/${m.id}/delete`, { reason: this.deleteReason.value.trim() }).subscribe({
      next: () => { this.busy.set(false); this.deleting.set(null); this.error.set(null); this.notice.set('Message deleted. The audit trail keeps a record of it.'); this.load(); },
      error: (e) => this.fail(e),
    });
  }
  private attachFiles: File[] = [];
  protected pickAttachments(e: Event): void { this.attachFiles = Array.from((e.target as HTMLInputElement).files ?? []).slice(0, 5); }

  protected downloadAttachment(f: MessageAttachment): void {
    this.api.blob(`${this.base()}/messages/attachments/${f.id}`).subscribe({ next: (r) => saveBlob(r.body as Blob, f.filename), error: (e) => this.fail(e) });
  }

  protected send(): void {
    if (this.msgForm.invalid) return;
    this.busy.set(true);
    const files = this.attachFiles;
    const done = () => { this.busy.set(false); this.error.set(null); this.attachFiles = []; this.msgForm.reset(); this.load(); };
    this.api.post<{ id: string }>(`${this.base()}/messages`, this.msgForm.getRawValue()).subscribe({
      next: (m) => {
        if (!files.length) { done(); return; }
        forkJoin(files.map((f) => { const form = new FormData(); form.append('file', f); return this.api.upload(`${this.base()}/messages/${m.id}/attachments`, form); })).subscribe({
          next: done,
          error: (e) => { this.fail(e); this.error.set('The message was sent, but a file could not be attached: ' + errorMessage(e)); this.load(); },
        });
      },
      error: (e) => this.fail(e),
    });
  }
  protected log(): void {
    if (this.logForm.invalid) return;
    this.busy.set(true);
    this.api.post(`${this.base()}/communications`, this.logForm.getRawValue()).subscribe({
      next: () => { this.busy.set(false); this.error.set(null); this.logForm.patchValue({ summary: '' }); this.load(); }, error: (e) => this.fail(e),
    });
  }
}

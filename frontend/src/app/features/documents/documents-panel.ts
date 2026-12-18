import { DatePipe } from '@angular/common';
import { Component, computed, inject, input, signal } from '@angular/core';
import { ReactiveFormsModule, FormBuilder, Validators } from '@angular/forms';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { AuthService } from '../../core/auth/auth.service';
import { Category, DocDetail, DocSummary, fileSize, LawyerOption, pretty } from '../../core/legal-models';
import { PageResponse } from '../../core/models';
import { ClientPaging } from '../../core/ui/client-paging';
import { Modal } from '../../core/ui/modal';
import { LetterMaker } from './letter-maker';
import { Pager } from '../../core/ui/pager';
import { RowAction, RowMenu } from '../../core/ui/row-menu';
import { LxSelect } from '../../core/ui/lx-select';
import { DocumentPreview, previewable } from './document-preview';

const LEVELS = ['GENERAL', 'INTERNAL', 'CONFIDENTIAL', 'HIGHLY_CONFIDENTIAL'];
const MAX = 25 * 1024 * 1024;

/** Document list for one matter (or the whole firm when no matterId is given), with upload and version management. */
@Component({
  selector: 'lx-documents-panel',
  imports: [LxSelect, Pager, RowMenu, ReactiveFormsModule, DatePipe, Modal, DocumentPreview, LetterMaker],
  template: `
    <div class="flex flex-wrap items-center justify-between gap-3">
      <input class="lx-input max-w-xs" type="search" placeholder="Search documents" aria-label="Search documents" [value]="initialQuery()" (input)="search($event)" />
      @if (matterId() && canUpload()) {
        <div class="flex flex-wrap gap-2">
          <lx-letter-maker [matterId]="matterId()!" (created)="flash('Letter saved as a document.'); load()" />
          <button class="lx-btn-primary" type="button" (click)="openUpload()">Upload document</button>
        </div>
      }
    </div>
    @if (error()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
    @if (notice()) { <p class="mt-3 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }

    <div class="lx-card mt-3 overflow-x-auto p-0">
      <table class="lx-table">
        <thead>
          <tr><th class="px-4 py-3">Document</th><th class="px-4 py-3">Confidentiality</th><th class="px-4 py-3">Version</th><th class="px-4 py-3">Updated</th><th class="px-4 py-3"><span class="sr-only">Actions</span></th></tr>
        </thead>
        <tbody>
          @for (d of paging.rows(); track d.id) {
            <tr class="border-b border-navy/5 last:border-0">
              <td class="px-4 py-3"><button type="button" class="text-left font-medium text-navy hover:text-gold-dark" (click)="open(d.id)">{{ d.title }}</button>
                <p class="text-xs text-navy/70">{{ d.filename }} - {{ size(d.sizeBytes) }}{{ d.matterReference ? ' - ' + d.matterReference : '' }}</p></td>
              <td class="px-4 py-3"><span [class]="d.confidentiality === 'HIGHLY_CONFIDENTIAL' ? 'lx-badge-bad' : 'lx-badge-neutral'">{{ pretty(d.confidentiality) }}</span></td>
              <td class="px-4 py-3">v{{ d.currentVersionNo }}</td>
              <td class="px-4 py-3 text-navy/70">{{ d.updatedAt | date: 'mediumDate' }}</td>
              <td class="lx-actions"><lx-row-menu [actions]="docActionsFor(d)" [label]="'Actions for ' + d.title" (selected)="onDocAction(d, $event)" /></td>
            </tr>
          } @empty { <tr><td colspan="5" class="px-4 py-10 text-center text-navy/70">No documents you can access.</td></tr> }
        </tbody>
      </table>
      <lx-pager [page]="paging.page()" [size]="paging.size()" [total]="paging.total()" (pageChange)="paging.goto($event)" (sizeChange)="paging.setSize($event)" />
    </div>

    @if (uploading()) {
      <lx-modal heading="Upload document" (closed)="uploading.set(false)">
        <form [formGroup]="form" (ngSubmit)="upload()" class="space-y-3" novalidate>
          <div><label class="lx-label" for="up-file">File (PDF, Word, Excel, PowerPoint, image or text; max 25 MB)</label>
            <input id="up-file" type="file" class="block text-sm" (change)="pickFile($event)" /></div>
          <div><label class="lx-label" for="up-title">Title</label><input id="up-title" class="lx-input" formControlName="title" /></div>
          <div class="grid gap-3 sm:grid-cols-2">
            <div><label class="lx-label" for="up-cat">Category</label>
              <select id="up-cat" class="lx-input" formControlName="categoryId"><option value="">None</option>@for (c of categories(); track c.id) { <option [value]="c.id">{{ c.name }}</option> }</select></div>
            <div><label class="lx-label" for="up-conf">Confidentiality</label>
              <select id="up-conf" class="lx-input" formControlName="confidentiality">@for (l of levels; track l) { <option [value]="l">{{ pretty(l) }}</option> }</select></div>
          </div>
          <p class="text-xs text-navy/70">Highly confidential documents are visible only to you, the lead lawyer and people you grant access to.</p>
          @if (formError()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="uploading.set(false)">Cancel</button>
            <button class="lx-btn-primary" type="submit" [disabled]="busy()">Upload</button></div>
        </form>
      </lx-modal>
    }

    @if (previewing(); as p) {
      <lx-document-preview [docId]="p.id" [version]="p.version" [filename]="p.filename" [contentType]="p.contentType" [officeConversion]="officeConversion()" (closed)="previewing.set(null)" />
    }

    @if (detail(); as d) {
      <lx-modal [heading]="d.title" (closed)="detail.set(null)">
        <p class="text-sm text-navy/70">{{ d.matterReference || 'Client document' }} - {{ pretty(d.confidentiality) }} - uploaded by {{ d.createdBy }}</p>
        <h3 class="mt-4 text-xs font-semibold uppercase tracking-wide text-navy/70">Versions</h3>
        <ul class="mt-1 divide-y divide-navy/5 text-sm">
          @for (v of d.versions; track v.versionNo) {
            <li class="flex items-center justify-between gap-2 py-2">
              <span>v{{ v.versionNo }} - {{ v.filename }} <span class="text-navy/70">({{ size(v.sizeBytes) }}, {{ v.uploadedBy }}, {{ v.uploadedAt | date: 'medium' }})</span>
                @if (v.comment) { <span class="block text-xs text-navy/70">{{ v.comment }}</span> }
                @if (v.versionNo === d.currentVersionNo) { <span class="lx-badge-ok ml-1">Current</span> }</span>
              <lx-row-menu [actions]="versionActions(v.contentType, v.versionNo === d.currentVersionNo ? false : d.access.canWrite)" [label]="'Actions for version ' + v.versionNo" (selected)="onVersion(d.id, v, $event)" />
            </li>
          }
        </ul>
        @if (restoring(); as r) {
          <div class="mt-3 rounded-lg bg-navy/5 p-3 text-sm" role="group" aria-label="Restore version">
            <p>Version {{ r }} becomes the newest version. Nothing is deleted; the history stays as it is.</p>
            <label class="lx-label mt-2" for="rv-note">Why (optional)</label>
            <input id="rv-note" class="lx-input" maxlength="500" [value]="restoreNote()" (input)="restoreNote.set($any($event.target).value)" />
            <div class="mt-2 flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="restoring.set(null)">Cancel</button>
              <button class="lx-btn-primary" type="button" (click)="restore(d.id, r)">Restore version {{ r }}</button></div>
          </div>
        }
        @if (d.access.canWrite) {
          <div class="mt-4 flex flex-wrap items-center gap-2 text-sm">
            <div class="w-full"><label class="lx-label" for="nv-note">What changed in the new version? (optional)</label>
              <input id="nv-note" class="lx-input" maxlength="500" [value]="changeNote()" (input)="changeNote.set($any($event.target).value)" /></div>
            <label class="lx-btn-ghost cursor-pointer">Upload new version<input type="file" class="sr-only" (change)="newVersion(d.id, $event)" /></label>
            @if (d.access.canShare && d.confidentiality !== 'HIGHLY_CONFIDENTIAL') {
              <button class="lx-btn-ghost" type="button" (click)="share(d)">{{ d.sharedWithClient ? 'Stop sharing with client' : 'Share with client' }}</button>
            }
            <button class="lx-btn-ghost" type="button" (click)="archive(d.id)">Archive</button>
          </div>
        }
        @if (d.access.canManagePermissions) {
          <div class="mt-4 border-t border-navy/10 pt-3">
            <h3 class="text-xs font-semibold uppercase tracking-wide text-navy/70">Explicit access</h3>
            <p class="text-xs text-navy/70">Required for highly confidential documents beyond you and the lead lawyer.</p>
            <div class="mt-2 max-h-36 space-y-1 overflow-y-auto">
              @for (u of lawyers(); track u.id) {
                <label class="flex items-center gap-2 text-sm"><input type="checkbox" [checked]="granted().has(u.id)" (change)="toggleGrant(u.id)" />{{ u.fullName }}</label>
              }
            </div>
            <button class="lx-btn-ghost mt-2" type="button" (click)="saveGrants(d.id)">Save access</button>
          </div>
        }
        @if (formError()) { <p class="mt-3 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ formError() }}</p> }
      </lx-modal>
    }
  `,
})
export class DocumentsPanel {
  readonly matterId = input<string | null>(null);
  /** A search the page opens with (for example from the global search). */
  readonly initialQuery = input('');
  private readonly api = inject(ApiService);
  private readonly auth = inject(AuthService);
  private readonly fb = inject(FormBuilder).nonNullable;
  protected readonly pretty = pretty;
  protected readonly size = fileSize;
  protected readonly paging = new ClientPaging(() => this.docs());
  protected readonly officeConversion = signal(false);
  protected readonly previewing = signal<{ id: string; version: number; filename: string; contentType: string } | null>(null);

  protected docActionsFor(d: DocSummary): RowAction[] {
    const list: RowAction[] = [];
    if (previewable(d.contentType, this.officeConversion())) list.push({ id: 'preview', label: 'Preview', icon: 'eye' });
    list.push({ id: 'open', label: 'Open details', icon: 'folder' }, { id: 'download', label: 'Download', icon: 'download' });
    return list;
  }

  protected readonly restoring = signal<number | null>(null);
  protected readonly changeNote = signal('');
  protected readonly restoreNote = signal('');

  protected versionActions(contentType: string, canRestore = false): RowAction[] {
    const list: RowAction[] = [];
    if (previewable(contentType, this.officeConversion())) list.push({ id: 'view', label: 'Preview', icon: 'eye' });
    list.push({ id: 'download', label: 'Download', icon: 'download' });
    if (canRestore) list.push({ id: 'restore', label: 'Restore this version', icon: 'refresh' });
    return list;
  }

  protected onVersion(docId: string, v: { versionNo: number; filename: string; contentType: string }, id: string): void {
    if (id === 'view') this.previewing.set({ id: docId, version: v.versionNo, filename: v.filename, contentType: v.contentType });
    else if (id === 'restore') { this.restoreNote.set(''); this.formError.set(null); this.restoring.set(v.versionNo); }
    else this.download(docId, v.versionNo, v.filename);
  }

  protected restore(id: string, versionNo: number): void {
    this.api.post<DocDetail>(`/documents/${id}/versions/${versionNo}/restore`, { comment: this.restoreNote().trim() }).subscribe({
      next: (d) => { this.restoring.set(null); this.restoreNote.set(''); this.detail.set(d); this.flash(`Version ${versionNo} restored as the newest version.`); this.load(); },
      error: (er) => this.formError.set(errorMessage(er)),
    });
  }

  protected onDocAction(d: DocSummary, id: string): void {
    if (id === 'preview') this.previewing.set({ id: d.id, version: d.currentVersionNo, filename: d.filename, contentType: d.contentType });
    if (id === 'open') this.open(d.id);
    else this.download(d.id, null, d.filename);
  }
  protected readonly levels = LEVELS;
  protected readonly docs = signal<DocSummary[]>([]);
  protected readonly categories = signal<Category[]>([]);
  protected readonly lawyers = signal<LawyerOption[]>([]);
  protected readonly detail = signal<DocDetail | null>(null);
  protected readonly granted = signal<Set<string>>(new Set());
  protected readonly uploading = signal(false);
  protected readonly busy = signal(false);
  protected readonly error = signal<string | null>(null);
  protected readonly notice = signal<string | null>(null);
  protected readonly formError = signal<string | null>(null);
  protected readonly canUpload = computed(() => this.auth.hasAny(['DOCUMENT_WRITE']));
  private file: File | null = null;
  private query = '';

  protected readonly form = this.fb.group({
    title: ['', [Validators.required, Validators.maxLength(250)]], categoryId: [''], confidentiality: ['INTERNAL'],
  });

  ngOnInit(): void {
    this.query = this.initialQuery();
    this.load();
    this.api.get<{ officeConversion: boolean }>('/documents/preview-options').subscribe({ next: (o) => this.officeConversion.set(o.officeConversion), error: () => undefined });
    this.api.get<Category[]>('/document-categories').subscribe({ next: (c) => this.categories.set(c), error: () => undefined });
  }

  protected search(e: Event): void { this.query = (e.target as HTMLInputElement).value; this.load(); }

  protected load(): void {
    const p = new URLSearchParams({ size: '50', q: this.query });
    if (this.matterId()) p.set('matterId', this.matterId()!);
    this.api.get<PageResponse<DocSummary>>(`/documents?${p}`).subscribe({
      next: (d) => this.docs.set(d.items), error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected openUpload(): void { this.file = null; this.form.reset({ title: '', categoryId: '', confidentiality: 'INTERNAL' }); this.formError.set(null); this.uploading.set(true); }

  protected pickFile(e: Event): void {
    this.file = (e.target as HTMLInputElement).files?.[0] ?? null;
    if (this.file && !this.form.controls.title.value) this.form.controls.title.setValue(this.file.name.replace(/\.[^.]+$/, ''));
  }

  protected upload(): void {
    if (!this.file) { this.formError.set('Choose a file.'); return; }
    if (this.file.size > MAX) { this.formError.set('The file is larger than 25 MB.'); return; }
    if (this.form.invalid) { this.formError.set('A title is required.'); return; }
    const v = this.form.getRawValue();
    const fd = new FormData();
    fd.append('file', this.file);
    fd.append('title', v.title);
    fd.append('matterId', this.matterId()!);
    if (v.categoryId) fd.append('categoryId', v.categoryId);
    fd.append('confidentiality', v.confidentiality);
    this.busy.set(true);
    this.api.upload<DocDetail>('/documents', fd).subscribe({
      next: () => { this.busy.set(false); this.uploading.set(false); this.flash('Document uploaded.'); this.load(); },
      error: (e) => { this.busy.set(false); this.formError.set(errorMessage(e)); },
    });
  }

  protected open(id: string): void {
    this.formError.set(null);
    this.api.get<DocDetail>(`/documents/${id}`).subscribe({
      next: (d) => {
        this.detail.set(d);
        this.granted.set(new Set(d.grantedUserIds));
        if (d.access.canManagePermissions && this.lawyers().length === 0) {
          this.api.get<LawyerOption[]>('/matters/assignable-lawyers').subscribe({ next: (l) => this.lawyers.set(l), error: () => undefined });
        }
      },
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected download(id: string, version: number | null, filename: string): void {
    this.api.blob(`/documents/${id}/download${version ? '?version=' + version : ''}`).subscribe({
      next: (r) => saveBlob(r.body as Blob, filename), error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected newVersion(id: string, e: Event): void {
    const f = (e.target as HTMLInputElement).files?.[0];
    if (!f) return;
    if (f.size > MAX) { this.formError.set('The file is larger than 25 MB.'); return; }
    const fd = new FormData();
    fd.append('file', f);
    if (this.changeNote().trim()) fd.append('comment', this.changeNote().trim());
    this.formError.set(null);
    this.api.upload<DocDetail>(`/documents/${id}/versions`, fd).subscribe({
      next: (d) => { this.detail.set(d); this.changeNote.set(''); this.flash('New version uploaded.'); this.load(); }, error: (er) => this.formError.set(errorMessage(er)),
    });
  }

  protected share(d: DocDetail): void {
    this.api.post<DocDetail>(`/documents/${d.id}/share`, { shared: !d.sharedWithClient }).subscribe({
      next: (x) => { this.detail.set(x); this.load(); }, error: (e) => this.formError.set(errorMessage(e)),
    });
  }

  protected archive(id: string): void {
    this.api.post<DocDetail>(`/documents/${id}/archive`).subscribe({
      next: () => { this.detail.set(null); this.flash('Document archived.'); this.load(); }, error: (e) => this.formError.set(errorMessage(e)),
    });
  }

  protected toggleGrant(id: string): void {
    const s = new Set(this.granted());
    if (s.has(id)) s.delete(id); else s.add(id);
    this.granted.set(s);
  }

  protected saveGrants(id: string): void {
    this.api.put<DocDetail>(`/documents/${id}/permissions`, { userIds: [...this.granted()] }).subscribe({
      next: (d) => { this.detail.set(d); this.flash('Access updated.'); }, error: (e) => this.formError.set(errorMessage(e)),
    });
  }

  protected flash(m: string): void { this.notice.set(m); setTimeout(() => this.notice.set(null), 4000); }
}

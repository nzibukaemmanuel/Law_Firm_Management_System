import { Component, DestroyRef, inject, input, output, signal } from '@angular/core';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { Modal } from '../../core/ui/modal';

/** Types the server will stream inline. Anything else (Word, Excel, PowerPoint) can only be downloaded. */
export const PREVIEW_TYPES = ['application/pdf', 'image/png', 'image/jpeg', 'text/plain', 'text/csv'];
export const previewable = (contentType: string): boolean => PREVIEW_TYPES.includes(contentType);

const MAX_TEXT = 200_000;

/** Shows a document inside the app: PDFs and images as they are, text as plain text (never as HTML). */
@Component({
  selector: 'lx-document-preview',
  imports: [Modal],
  template: `
    <lx-modal [heading]="filename()" [wide]="true" (closed)="closed.emit()">
      @if (error()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @else if (loading()) { <p class="py-10 text-center text-sm text-navy/70" role="status">Loading preview...</p> }
      @else if (kind() === 'pdf') { <iframe class="h-[70vh] w-full rounded-lg border border-navy/10" [src]="url()" [title]="'Preview of ' + filename()"></iframe> }
      @else if (kind() === 'image') { <img class="mx-auto max-h-[70vh] max-w-full rounded-lg" [src]="url()" [alt]="'Preview of ' + filename()" /> }
      @else if (kind() === 'text') {
        <pre class="max-h-[70vh] overflow-auto whitespace-pre-wrap rounded-lg bg-soft p-3 text-xs" tabindex="0" [attr.aria-label]="'Contents of ' + filename()">{{ text() }}</pre>
        @if (truncated()) { <p class="mt-2 text-xs text-navy/70">Only the start of the file is shown. Download it to read the rest.</p> }
      }
      <div class="mt-4 flex justify-end gap-2">
        <button class="lx-btn-ghost" type="button" [disabled]="!blob()" (click)="download()">Download</button>
        <button class="lx-btn-primary" type="button" (click)="closed.emit()">Close</button>
      </div>
    </lx-modal>
  `,
})
export class DocumentPreview {
  readonly docId = input.required<string>();
  readonly version = input.required<number>();
  readonly filename = input.required<string>();
  readonly contentType = input.required<string>();
  readonly closed = output<void>();
  private readonly api = inject(ApiService);
  private readonly sanitizer = inject(DomSanitizer);
  protected readonly loading = signal(true);
  protected readonly error = signal<string | null>(null);
  protected readonly kind = signal<'pdf' | 'image' | 'text' | null>(null);
  protected readonly url = signal<SafeResourceUrl | string>('');
  protected readonly text = signal('');
  protected readonly truncated = signal(false);
  protected readonly blob = signal<Blob | null>(null);
  private objectUrl: string | null = null;

  constructor() {
    inject(DestroyRef).onDestroy(() => { if (this.objectUrl) URL.revokeObjectURL(this.objectUrl); });
    queueMicrotask(() => this.load());
  }

  private load(): void {
    const type = this.contentType();
    if (!previewable(type)) { this.loading.set(false); this.error.set('This file type cannot be previewed. Download it instead.'); return; }
    this.api.blob(`/documents/${this.docId()}/preview?version=${this.version()}`).subscribe({
      next: async (r) => {
        const b = r.body as Blob;
        this.blob.set(b);
        if (type.startsWith('text/')) {
          const t = await b.text();
          this.truncated.set(t.length > MAX_TEXT);
          this.text.set(t.slice(0, MAX_TEXT));
          this.kind.set('text');
        } else {
          this.objectUrl = URL.createObjectURL(b);
          this.url.set(type === 'application/pdf' ? this.sanitizer.bypassSecurityTrustResourceUrl(this.objectUrl) : this.objectUrl);
          this.kind.set(type === 'application/pdf' ? 'pdf' : 'image');
        }
        this.loading.set(false);
      },
      error: (e) => { this.loading.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected download(): void { const b = this.blob(); if (b) saveBlob(b, this.filename()); }
}

import { Component, DestroyRef, inject, input, output, signal } from '@angular/core';
import { DomSanitizer, SafeResourceUrl } from '@angular/platform-browser';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { Modal } from '../../core/ui/modal';

/** Types the server will stream inline as they are. */
export const PREVIEW_TYPES = ['application/pdf', 'image/png', 'image/jpeg', 'text/plain', 'text/csv'];
/** Word, Excel and PowerPoint: shown as a PDF made by the server's converter, when the firm has set that up. */
export const OFFICE_TYPES = [
  'application/msword', 'application/vnd.openxmlformats-officedocument.wordprocessingml.document',
  'application/vnd.ms-excel', 'application/vnd.openxmlformats-officedocument.spreadsheetml.sheet',
  'application/vnd.ms-powerpoint', 'application/vnd.openxmlformats-officedocument.presentationml.presentation',
];
export const previewable = (contentType: string, officeConversion = false): boolean =>
  PREVIEW_TYPES.includes(contentType) || (officeConversion && OFFICE_TYPES.includes(contentType));

const MAX_TEXT = 200_000;

/** Shows a document inside the app: PDFs and images as they are, text as plain text (never as HTML). */
@Component({
  selector: 'lx-document-preview',
  imports: [Modal],
  template: `
    <lx-modal [heading]="filename()" [full]="true" (closed)="closed.emit()">
      @if (error()) { <p class="rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }
      @else if (loading()) { <p class="py-10 text-center text-sm text-navy/70" role="status">Loading preview...</p> }
      @else if (kind() === 'pdf') { <iframe class="min-h-0 w-full flex-1 rounded-lg border border-navy/10" [src]="url()" [title]="'Preview of ' + filename()"></iframe> }
      @else if (kind() === 'image') { <img class="mx-auto min-h-0 max-w-full flex-1 rounded-lg object-contain" [src]="url()" [alt]="'Preview of ' + filename()" /> }
      @else if (kind() === 'text') {
        <pre class="min-h-0 flex-1 overflow-auto whitespace-pre-wrap rounded-lg bg-soft p-3 text-xs" tabindex="0" [attr.aria-label]="'Contents of ' + filename()">{{ text() }}</pre>
        @if (truncated()) { <p class="mt-2 text-xs text-navy/70">Only the start of the file is shown. Download it to read the rest.</p> }
      }
      <div class="mt-3 flex shrink-0 justify-end gap-2">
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
  /** True when the server can turn Word, Excel and PowerPoint files into a PDF for viewing. */
  readonly officeConversion = input(false);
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
    if (!previewable(type, this.officeConversion())) { this.loading.set(false); this.error.set('This file type cannot be previewed. Download it instead.'); return; }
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
          const asPdf = type === 'application/pdf' || OFFICE_TYPES.includes(type);
          // The fragment fits the page to the width and hides the viewer's own toolbar (which has a download button);
          // the file is only shown, never saved. Saving is the Download button, which is a separate, deliberate click.
          this.url.set(asPdf ? this.sanitizer.bypassSecurityTrustResourceUrl(this.objectUrl + '#toolbar=0&navpanes=0&view=FitH') : this.objectUrl);
          this.kind.set(asPdf ? 'pdf' : 'image');
        }
        this.loading.set(false);
      },
      error: (e) => { this.loading.set(false); this.error.set(errorMessage(e)); },
    });
  }

  /** Always the file as it was uploaded, even when the preview on screen was converted to a PDF. */
  protected download(): void {
    if (OFFICE_TYPES.includes(this.contentType())) {
      this.api.blob(`/documents/${this.docId()}/download?version=${this.version()}`).subscribe({
        next: (r) => saveBlob(r.body as Blob, this.filename()),
        error: (e) => this.error.set(errorMessage(e)),
      });
      return;
    }
    const b = this.blob();
    if (b) saveBlob(b, this.filename());
  }
}

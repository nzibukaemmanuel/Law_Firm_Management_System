import { Component, inject } from '@angular/core';
import { ActivatedRoute } from '@angular/router';
import { DocumentsPanel } from './documents-panel';

/** Firm-wide document list, limited by the API to what the user may open. Uploads happen inside a matter. */
@Component({
  selector: 'lx-documents-page',
  imports: [DocumentsPanel],
  template: `
    <section class="mx-auto max-w-6xl">
      <h1 class="font-serif text-3xl font-semibold text-navy">Documents</h1>
      <p class="mb-6 text-navy/70">Documents you are allowed to open. To add a document, open the matter and use its Documents tab.</p>
      <lx-documents-panel [initialQuery]="q" />
    </section>
  `,
})
export class DocumentsPage {
  /** Opened from the global search with ?q=... */
  protected readonly q = inject(ActivatedRoute).snapshot.queryParamMap.get('q') ?? '';
}

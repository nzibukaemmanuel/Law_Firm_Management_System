import { Component, inject, signal } from '@angular/core';
import { RouterLink } from '@angular/router';
import { ApiService, errorMessage, saveBlob } from '../../core/api.service';
import { ImportReport, pretty } from '../../core/legal-models';
import { ClientPaging } from '../../core/ui/client-paging';
import { TableSearch } from '../../core/ui/table-search';
import { Pager } from '../../core/ui/pager';

@Component({
  selector: 'lx-client-import',
  imports: [TableSearch, RouterLink, Pager],
  template: `
    <section class="mx-auto max-w-7xl">
      <a routerLink="/clients" class="text-sm text-navy/70 hover:text-navy">&larr; All clients</a>
      <h1 class="mt-3 font-serif text-3xl font-semibold text-navy">Import clients from Excel</h1>
      <p class="text-navy/70">Always check the report first. Existing clients are never overwritten; suspected duplicates are skipped.</p>

      <ol class="lx-card mt-6 space-y-4 text-sm">
        <li><span class="font-semibold">1.</span> Download the template and fill it in (up to 1,000 rows).
          <button class="lx-btn-ghost ml-2" type="button" (click)="template()">Download template</button></li>
        <li><span class="font-semibold">2.</span> Choose your completed .xlsx file:
          <input class="mt-2 block text-sm" type="file" accept=".xlsx" (change)="pick($event)" aria-label="Excel file" /></li>
        <li><span class="font-semibold">3.</span> Check the file, then import.
          <span class="mt-2 flex gap-2">
            <button class="lx-btn-ghost" type="button" [disabled]="!file() || busy()" (click)="run(true)">Check file (no changes)</button>
            <button class="lx-btn-primary" type="button" [disabled]="!canImport() || busy()" (click)="run(false)">Import</button></span>
          @if (file() && !checked()) { <span class="mt-1 block text-xs text-navy/70">Run the check first; Import unlocks after a check with no row errors blocking it.</span> }</li>
      </ol>

      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      @if (report(); as r) {
        <div class="lx-card mt-4">
          <h2 class="text-sm font-semibold text-navy">{{ r.dryRun ? 'Check result (nothing was saved)' : 'Import result' }}</h2>
          <p class="mt-2 text-sm">{{ r.total }} row(s): <strong>{{ r.imported }}</strong> {{ r.dryRun ? 'ready to import' : 'imported' }},
            <strong>{{ r.duplicates }}</strong> skipped as duplicates, <strong>{{ r.errors }}</strong> with errors.</p>
          <lx-table-search [paging]="paging" />
          <div class="mt-3 overflow-x-auto">
            <table class="lx-table">
              <thead><tr><th>Row</th><th>Client</th><th>Outcome</th><th>Details</th></tr></thead>
              <tbody>@for (x of paging.rows(); track x.row) {
                <tr class="border-b border-navy/5"><td class="py-2">{{ x.row }}</td><td>{{ x.displayName || '-' }} {{ x.reference || '' }}</td>
                  <td><span [class]="x.outcome === 'ERROR' ? 'lx-badge-bad' : x.outcome === 'DUPLICATE' ? 'lx-badge-neutral' : 'lx-badge-ok'">{{ pretty(x.outcome) }}</span></td>
                  <td class="lx-wrap text-navy/70">{{ x.message }}</td></tr> }</tbody>
            </table>
            <lx-pager [page]="paging.page()" [size]="paging.size()" [total]="paging.total()" (pageChange)="paging.goto($event)" (sizeChange)="paging.setSize($event)" />
          </div>
        </div>
      }
    </section>
  `,
})
export class ClientImportPage {
  private readonly api = inject(ApiService);
  protected readonly pretty = pretty;
  protected readonly file = signal<File | null>(null);
  protected readonly report = signal<ImportReport | null>(null);
  protected readonly paging = new ClientPaging(() => this.report()?.rows ?? []);
  protected readonly busy = signal(false);
  protected readonly checked = signal(false);
  protected readonly error = signal<string | null>(null);

  protected canImport(): boolean { return !!this.file() && this.checked(); }

  protected pick(ev: Event): void {
    this.file.set((ev.target as HTMLInputElement).files?.[0] ?? null);
    this.report.set(null);
    this.checked.set(false);
  }

  protected template(): void {
    this.api.blob('/clients/import-template').subscribe({
      next: (r) => saveBlob(r.body as Blob, 'lexora-client-import-template.xlsx'), error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected run(dryRun: boolean): void {
    const f = this.file();
    if (!f) return;
    const form = new FormData();
    form.append('file', f);
    this.busy.set(true);
    this.error.set(null);
    this.api.upload<ImportReport>(`/clients/import?dryRun=${dryRun}`, form).subscribe({
      next: (r) => { this.report.set(r); this.busy.set(false); if (dryRun) this.checked.set(true); else this.checked.set(false); },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }
}

import { Component, inject, signal } from '@angular/core';
import { DatePipe } from '@angular/common';
import { FormBuilder, ReactiveFormsModule, Validators } from '@angular/forms';
import { ApiService, errorMessage } from '../../core/api.service';
import { ClientPaging } from '../../core/ui/client-paging';
import { TableSearch } from '../../core/ui/table-search';
import { Modal } from '../../core/ui/modal';
import { Pager } from '../../core/ui/pager';
import { RowMenu } from '../../core/ui/row-menu';

interface QuarantinedFile {
  versionId: string;
  documentId: string;
  title: string;
  versionNo: number;
  filename: string;
  signature: string | null;
  quarantinedAt: string;
}
interface RescanResult { scanned: number; quarantined: number; failed: number }

@Component({
  selector: 'lx-quarantine',
  imports: [TableSearch, Pager, RowMenu, ReactiveFormsModule, DatePipe, Modal],
  template: `
    <section class="mx-auto max-w-7xl">
      <div class="flex flex-wrap items-end justify-between gap-3">
        <div><h1 class="font-serif text-3xl font-semibold text-navy">Quarantined files</h1>
          <p class="text-navy/70">Files that failed a virus scan. They cannot be opened by anyone until released. Stored files are re-scanned every hour.</p></div>
        <button class="lx-btn-primary" type="button" (click)="scanNow()" [disabled]="busy()">Scan now</button>
      </div>
      @if (notice()) { <p class="mt-4 rounded-lg bg-success/10 p-3 text-sm text-success" role="status">{{ notice() }}</p> }
      @if (error()) { <p class="mt-4 rounded-lg bg-danger/10 p-3 text-sm text-danger" role="alert">{{ error() }}</p> }

      <lx-table-search [paging]="paging" />
      <div class="lx-card mt-6 overflow-x-auto p-0">
        <table class="lx-table">
          <thead>
            <tr><th class="p-3">Document</th><th class="p-3">File</th><th class="p-3">Threat</th><th class="p-3">Found</th><th class="p-3"><span class="sr-only">Actions</span></th></tr>
          </thead>
          <tbody>
            @for (f of paging.rows(); track f.versionId) {
              <tr class="border-t border-navy/10">
                <td class="p-3">{{ f.title }} <span class="text-xs text-navy/70">v{{ f.versionNo }}</span></td>
                <td class="p-3">{{ f.filename }}</td>
                <td class="p-3 font-mono text-xs">{{ f.signature }}</td>
                <td class="p-3">{{ f.quarantinedAt | date: 'medium' }}</td>
                <td class="lx-actions"><lx-row-menu [actions]="[{ id: 'release', label: 'Release file', icon: 'check' }]" [label]="'Actions for ' + f.filename" (selected)="open(f)" /></td>
              </tr>
            } @empty {
              <tr><td class="p-6 text-center text-navy/70" colspan="5">No quarantined files.</td></tr>
            }
          </tbody>
        </table>
        <lx-pager [page]="paging.page()" [size]="paging.size()" [total]="paging.total()" (pageChange)="paging.goto($event)" (sizeChange)="paging.setSize($event)" />
      </div>
    </section>

    @if (releasing(); as f) {
      <lx-modal heading="Release file" (closed)="releasing.set(null)">
        <form [formGroup]="form" (ngSubmit)="release(f)" class="space-y-4" novalidate>
          <p class="text-sm">Only release <strong>{{ f.filename }}</strong> if you have confirmed it is safe. The reason is recorded in the audit log.</p>
          <div><label class="lx-label" for="qr">Reason</label><textarea id="qr" class="lx-input" rows="3" maxlength="500" formControlName="reason"></textarea></div>
          <div class="flex justify-end gap-2"><button class="lx-btn-ghost" type="button" (click)="releasing.set(null)">Cancel</button>
            <button class="lx-btn-primary" type="submit" [disabled]="busy()">Release</button></div>
        </form>
      </lx-modal>
    }
  `,
})
export class Quarantine {
  private readonly api = inject(ApiService);
  private readonly fb = inject(FormBuilder);
  protected readonly files = signal<QuarantinedFile[]>([]);
  protected readonly busy = signal(false);
  protected readonly notice = signal<string | null>(null);
  protected readonly error = signal<string | null>(null);
  protected readonly releasing = signal<QuarantinedFile | null>(null);
  protected readonly form = this.fb.group({ reason: ['', [Validators.required, Validators.maxLength(500)]] });

  constructor() { this.load(); }

  private load(): void {
    this.api.get<QuarantinedFile[]>('/document-quarantine').subscribe({
      next: (r) => this.files.set(r),
      error: (e) => this.error.set(errorMessage(e)),
    });
  }

  protected scanNow(): void {
    this.busy.set(true);
    this.error.set(null);
    this.api.post<RescanResult>('/document-quarantine/rescan').subscribe({
      next: (r) => {
        this.busy.set(false);
        this.notice.set(`Scanned ${r.scanned} file(s); ${r.quarantined} quarantined${r.failed ? `, ${r.failed} could not be scanned` : ''}.`);
        this.load();
      },
      error: (e) => { this.busy.set(false); this.error.set(errorMessage(e)); },
    });
  }

  protected readonly paging = new ClientPaging(() => this.files());

  protected open(f: QuarantinedFile): void { this.form.reset({ reason: '' }); this.releasing.set(f); }

  protected release(f: QuarantinedFile): void {
    if (this.form.invalid) { this.form.markAllAsTouched(); return; }
    this.busy.set(true);
    this.api.post(`/document-quarantine/${f.versionId}/release`, this.form.getRawValue()).subscribe({
      next: () => { this.busy.set(false); this.releasing.set(null); this.notice.set('File released.'); this.load(); },
      error: (e) => { this.busy.set(false); this.releasing.set(null); this.error.set(errorMessage(e)); },
    });
  }
}

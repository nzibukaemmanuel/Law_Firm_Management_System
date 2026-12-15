import { AfterViewInit, Component, ElementRef, input, output, viewChild } from '@angular/core';

/** Accessible modal built on the native <dialog> (focus trap, Esc to close, inert background). */
@Component({
  selector: 'lx-modal',
  template: `
    <dialog #dlg class="m-auto w-[calc(100%-2rem)] rounded-xl bg-white p-0 text-navy shadow-xl backdrop:bg-navy/50"
            [class.max-w-lg]="!wide()" [class.max-w-5xl]="wide()" [attr.aria-labelledby]="'modal-title'" (close)="closed.emit()" (click)="backdrop($event)">
      <div class="p-6">
        <h2 id="modal-title" class="font-serif text-xl font-semibold">{{ heading() }}</h2>
        <div class="mt-4"><ng-content /></div>
      </div>
    </dialog>
  `,
})
export class Modal implements AfterViewInit {
  readonly heading = input.required<string>();
  /** A wider dialog, for content such as a document preview. */
  readonly wide = input(false);
  readonly closed = output<void>();
  private readonly dlg = viewChild.required<ElementRef<HTMLDialogElement>>('dlg');

  ngAfterViewInit(): void { this.dlg().nativeElement.showModal(); }
  backdrop(e: MouseEvent): void { if (e.target === this.dlg().nativeElement) this.dlg().nativeElement.close(); }
  close(): void { this.dlg().nativeElement.close(); }
}
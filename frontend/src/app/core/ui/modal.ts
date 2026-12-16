import { AfterViewInit, Component, ElementRef, input, output, viewChild } from '@angular/core';

/** Accessible modal built on the native <dialog> (focus trap, Esc to close, inert background). */
@Component({
  selector: 'lx-modal',
  template: `
    <dialog #dlg class="m-auto rounded-xl bg-white p-0 text-navy shadow-xl backdrop:bg-navy/50"
            [class]="full() ? 'h-screen max-h-none w-screen max-w-none !rounded-none' : (wide() ? 'w-[calc(100%-2rem)] max-w-5xl' : 'w-[calc(100%-2rem)] max-w-lg')" [attr.aria-labelledby]="'modal-title'" (close)="closed.emit()" (click)="backdrop($event)">
      <div [class]="full() ? 'flex h-full flex-col p-4' : 'p-6'">
        <h2 id="modal-title" class="font-serif text-xl font-semibold">{{ heading() }}</h2>
        <div [class]="full() ? 'mt-3 flex min-h-0 flex-1 flex-col' : 'mt-4'"><ng-content /></div>
      </div>
    </dialog>
  `,
})
export class Modal implements AfterViewInit {
  readonly heading = input.required<string>();
  /** A wider dialog, for content such as a document preview. */
  readonly wide = input(false);
  /** Nearly the whole screen, with the content stretched to fill it (document preview). */
  readonly full = input(false);
  readonly closed = output<void>();
  private readonly dlg = viewChild.required<ElementRef<HTMLDialogElement>>('dlg');

  ngAfterViewInit(): void { this.dlg().nativeElement.showModal(); }
  backdrop(e: MouseEvent): void { if (e.target === this.dlg().nativeElement) this.dlg().nativeElement.close(); }
  close(): void { this.dlg().nativeElement.close(); }
}
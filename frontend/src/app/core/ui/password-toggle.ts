import { Directive, ElementRef, OnDestroy, OnInit, Renderer2, inject } from '@angular/core';

const EYE =
  '<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M2 12s3.6-7 10-7 10 7 10 7-3.6 7-10 7S2 12 2 12z"/><circle cx="12" cy="12" r="3"/></svg>';
const EYE_OFF =
  '<svg viewBox="0 0 24 24" width="20" height="20" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round" aria-hidden="true"><path d="M17.9 17.9A10.9 10.9 0 0 1 12 19c-6.4 0-10-7-10-7a18.6 18.6 0 0 1 4.1-5"/><path d="M9.9 4.2A10.4 10.4 0 0 1 12 4c6.4 0 10 7 10 7a18.5 18.5 0 0 1-2.2 3.2"/><path d="M14.1 14.1a3 3 0 1 1-4.2-4.2"/><path d="m2 2 20 20"/></svg>';

/**
 * Adds a show/hide button to a password input. Put the attribute on the input: it is wrapped so the button sits
 * inside the field and is reachable by keyboard and screen readers. The field starts hidden.
 */
@Directive({ selector: 'input[lxPasswordToggle]' })
export class PasswordToggle implements OnInit, OnDestroy {
  private readonly input = inject<ElementRef<HTMLInputElement>>(ElementRef).nativeElement;
  private readonly r = inject(Renderer2);
  private button?: HTMLButtonElement;
  private wrapper?: HTMLElement;
  private unlisten?: () => void;

  ngOnInit(): void {
    const parent = this.input.parentNode;
    if (!parent) return;
    this.wrapper = this.r.createElement('div');
    this.r.addClass(this.wrapper, 'relative');
    this.r.insertBefore(parent, this.wrapper, this.input);
    this.r.appendChild(this.wrapper, this.input);
    this.r.setStyle(this.input, 'padding-right', '2.75rem');

    this.button = this.r.createElement('button');
    this.r.setAttribute(this.button, 'type', 'button');
    this.r.addClass(this.button, 'absolute');
    this.r.addClass(this.button, 'inset-y-0');
    this.r.addClass(this.button, 'right-0');
    this.r.addClass(this.button, 'flex');
    this.r.addClass(this.button, 'items-center');
    this.r.addClass(this.button, 'px-3');
    this.r.addClass(this.button, 'text-navy/70');
    this.r.addClass(this.button, 'hover:text-navy');
    this.r.addClass(this.button, 'focus-visible:outline-2');
    this.r.addClass(this.button, 'rounded-lg');
    this.r.appendChild(this.wrapper, this.button);
    this.render(false);
    this.unlisten = this.r.listen(this.button, 'click', () => this.render(this.input.type === 'password'));
  }

  private render(show: boolean): void {
    if (!this.button) return;
    this.input.type = show ? 'text' : 'password';
    this.button.innerHTML = show ? EYE_OFF : EYE;
    this.r.setAttribute(this.button, 'aria-label', show ? 'Hide password' : 'Show password');
    this.r.setAttribute(this.button, 'aria-pressed', String(show));
  }

  ngOnDestroy(): void {
    this.unlisten?.();
  }
}

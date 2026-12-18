import { Component, computed, input } from '@angular/core';

type Variant = 'full' | 'compact' | 'icon' | 'stacked';
type Size = 'sm' | 'md' | 'lg';

const SHIELD: Record<Size, string> = { sm: 'h-9', md: 'h-12', lg: 'h-28' };
const NAME: Record<Size, string> = { sm: 'text-xl', md: 'text-3xl', lg: 'text-5xl' };
const SUB: Record<Size, string> = { sm: 'mt-1 text-[0.5rem] tracking-[0.12em]', md: 'mt-1 text-[0.6rem] tracking-[0.16em]', lg: 'mt-2 text-xs tracking-[0.2em]' };
const TAG: Record<Size, string> = { sm: 'text-[0.55rem]', md: 'text-xs', lg: 'text-base' };

/**
 * The LEXORA mark: the navy-and-gold shield with the scales of justice, and beside it the name, the descriptor
 * "Law Firm Management System" and, in the full version, the line "Manage with clarity. Practice with confidence.".
 * The words are real text, so they stay sharp at every size and can be read by a screen reader as one label.
 *  - full: shield, name, descriptor and tagline (sign-in screens)
 *  - compact: shield, name and descriptor (headers)
 *  - stacked: a centred hero for wide empty spaces: large shield, name below it, descriptor between gold rules
 *  - icon: the shield alone (collapsed menu, small spaces)
 */
@Component({
  selector: 'lx-logo',
  template: `
    @if (variant() === 'stacked') {
      <span class="flex flex-col items-center text-center text-navy" role="img" aria-label="LEXORA Law Firm Management System">
        <img src="brand/lexora-shield.png" alt="" aria-hidden="true" width="309" height="360" class="h-40 w-auto [@media(min-height:880px)]:h-52" />
        <span class="mt-6 font-serif text-6xl font-bold tracking-wide xl:text-7xl" aria-hidden="true">LEXORA</span>
        <span class="mt-4 flex items-center gap-4 text-xs font-medium uppercase tracking-[0.3em] text-slate-brand xl:text-sm" aria-hidden="true">
          <span class="h-px w-10 bg-gold xl:w-16"></span>Law Firm Management System<span class="h-px w-10 bg-gold xl:w-16"></span>
        </span>
      </span>
    } @else {
    <span class="inline-flex items-center gap-3 text-navy" role="img" aria-label="LEXORA Law Firm Management System">
      <img src="brand/lexora-shield.png" alt="" aria-hidden="true" width="309" height="360" class="w-auto shrink-0" [class]="shield()" />
      @if (variant() !== 'icon') {
        <span class="flex min-w-0 flex-col leading-none" aria-hidden="true">
          <span class="font-serif font-bold tracking-wide" [class]="name()">LEXORA</span>
          <span class="whitespace-nowrap font-medium uppercase text-slate-brand" [class]="sub()">Law Firm Management System</span>
          @if (variant() === 'full') {
            <span class="mt-3 flex items-center gap-2 italic text-navy/80" [class]="tag()">
              <span class="h-px w-8 bg-gold"></span>Manage with clarity. Practice with confidence.<span class="h-px w-8 bg-gold"></span>
            </span>
          }
        </span>
      }
    </span>
    }
  `,
})
export class Logo {
  readonly variant = input<Variant>('compact');
  readonly size = input<Size>('md');

  protected readonly shield = computed(() => SHIELD[this.size()]);
  protected readonly name = computed(() => NAME[this.size()]);
  protected readonly sub = computed(() => SUB[this.size()]);
  protected readonly tag = computed(() => TAG[this.size()]);
}

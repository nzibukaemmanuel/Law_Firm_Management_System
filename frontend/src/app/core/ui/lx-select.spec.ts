import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { FormControl, ReactiveFormsModule } from '@angular/forms';
import { LxSelect } from './lx-select';

@Component({
  imports: [ReactiveFormsModule, LxSelect],
  template: `
    <label for="st">Status</label>
    <select id="st" class="lx-input" [formControl]="status">
      <option value="">All</option><option value="ACTIVE">Active</option><option value="CLOSED" disabled>Closed</option>
    </select>
  `,
})
class Host { status = new FormControl('', { nonNullable: true }); }

describe('LxSelect', () => {
  function setup() {
    const f = TestBed.createComponent(Host);
    f.detectChanges();
    const el = f.nativeElement as HTMLElement;
    return { f, el, host: f.componentInstance, button: el.querySelector('button.lx-select-btn') as HTMLButtonElement, select: el.querySelector('select') as HTMLSelectElement };
  }

  it('hides the real select, shows the chosen text on a labelled button', () => {
    const { button, select } = setup();
    expect(select.classList.contains('lx-native-hidden')).toBe(true);
    expect(button.textContent).toContain('All');
    expect(button.getAttribute('aria-haspopup')).toBe('listbox');
    expect(button.getAttribute('aria-labelledby')).toBe('st-label'.replace('st-label', select.labels![0].id));
  });

  it('opens a listbox card, picks an option into the form control and closes', () => {
    const { f, el, host, button } = setup();
    button.click();
    const options = Array.from(el.querySelectorAll('[role=option]')) as HTMLButtonElement[];
    expect(options.map((o) => o.textContent!.trim())).toEqual(['All', 'Active', 'Closed']);
    expect(options[2].disabled).toBe(true);
    expect(options[0].getAttribute('aria-selected')).toBe('true');

    options[1].click();
    f.detectChanges();
    expect(host.status.value).toBe('ACTIVE');
    expect(button.textContent).toContain('Active');
    expect(el.querySelector('[role=listbox]')).toBeNull();
  });

  it('follows programmatic changes and disabling, and Escape closes the list', () => {
    const { f, el, host, button } = setup();
    host.status.setValue('ACTIVE');
    f.detectChanges();
    expect(button.textContent).toContain('Active');
    host.status.disable();
    f.detectChanges();
    expect(button.disabled).toBe(true);
    host.status.enable();
    f.detectChanges();

    button.click();
    (el.querySelector('[role=listbox]') as HTMLElement).dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    expect(el.querySelector('[role=listbox]')).toBeNull();
  });

  it('cleans up its button when the select is removed', () => {
    const { f, el } = setup();
    f.destroy();
    expect(el.querySelector('button.lx-select-btn')).toBeNull();
  });
});

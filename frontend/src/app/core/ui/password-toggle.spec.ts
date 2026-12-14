import { Component } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { PasswordToggle } from './password-toggle';

@Component({ imports: [PasswordToggle], template: `<div><input id="p" type="password" lxPasswordToggle /></div>` })
class Host {}

describe('PasswordToggle', () => {
  it('starts hidden and shows or hides the password when the button is pressed', () => {
    const fixture = TestBed.createComponent(Host);
    fixture.detectChanges();
    const root: HTMLElement = fixture.nativeElement;
    const input = root.querySelector('input')!;
    const button = root.querySelector('button')!;

    expect(input.type).toBe('password');
    expect(button.getAttribute('aria-label')).toBe('Show password');
    expect(input.parentElement).toBe(button.parentElement); // button sits in the same wrapper as the field

    button.click();
    expect(input.type).toBe('text');
    expect(button.getAttribute('aria-label')).toBe('Hide password');
    expect(button.getAttribute('aria-pressed')).toBe('true');

    button.click();
    expect(input.type).toBe('password');
    expect(button.getAttribute('aria-pressed')).toBe('false');
  });
});

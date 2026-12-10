import { AbstractControl, ValidationErrors } from '@angular/forms';

/** Mirrors the backend PasswordPolicy (12-128 chars, upper, lower, digit). The backend is authoritative. */
export function passwordPolicy(c: AbstractControl): ValidationErrors | null {
  const v = (c.value ?? '') as string;
  const ok = v.length >= 12 && v.length <= 128 && /[A-Z]/.test(v) && /[a-z]/.test(v) && /\d/.test(v);
  return ok ? null : { policy: true };
}

export const PASSWORD_HINT = 'At least 12 characters with upper-case, lower-case and a number.';
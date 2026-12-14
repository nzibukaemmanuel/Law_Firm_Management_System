export interface TimeForm { matterId: string; workDate: string; hours: string; hourlyRate: string; billable: boolean; description: string; }

export interface TimePayload { matterId: string; workDate: string; hours: number; hourlyRate: number; billable: boolean; description: string; }

/** Checks what the person typed and returns the request body, or a plain message about what to fix. */
export function buildTimeEntry(f: TimeForm): { ok: true; payload: TimePayload } | { ok: false; message: string } {
  if (!f.matterId) return { ok: false, message: 'Choose a matter.' };
  if (!/^\d{4}-\d{2}-\d{2}/.test(f.workDate)) return { ok: false, message: 'Choose the date you worked.' };
  const hours = Number(f.hours);
  if (!Number.isFinite(hours) || hours < 0.01 || hours > 24) return { ok: false, message: 'Hours must be between 0.01 and 24.' };
  const rate = Number(f.hourlyRate);
  if (!Number.isInteger(rate) || rate < 0) return { ok: false, message: 'The hourly rate must be a whole number of RWF.' };
  const description = f.description.trim();
  if (!description) return { ok: false, message: 'Say what you did.' };
  if (description.length > 500) return { ok: false, message: 'Keep the description under 500 characters.' };
  return { ok: true, payload: { matterId: f.matterId, workDate: f.workDate.slice(0, 10), hours: Math.round(hours * 100) / 100, hourlyRate: rate, billable: f.billable, description } };
}

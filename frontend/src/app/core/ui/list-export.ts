import { ApiService, errorMessage, saveBlob } from '../api.service';

/** Downloads a list as a spreadsheet (CSV) through the authenticated API. `done` gets an error message, or null on success. */
export function downloadCsv(api: ApiService, path: string, params: Record<string, string>, filename: string, done: (error: string | null) => void): void {
  const qs = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) if (v && v.trim()) qs.set(k, v.trim());
  api.blob(`${path}${qs.size ? '?' + qs : ''}`).subscribe({
    next: (r) => { saveBlob(r.body as Blob, filename); done(null); },
    error: (e) => done(errorMessage(e)),
  });
}

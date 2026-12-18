import { ApiService, errorMessage, saveBlob } from '../api.service';

/** Downloads a file (a CSV spreadsheet or a PDF) through the authenticated API. `done` gets an error message, or null on success. */
export function downloadFile(api: ApiService, path: string, params: Record<string, string>, filename: string, done: (error: string | null) => void): void {
  const qs = new URLSearchParams();
  for (const [k, v] of Object.entries(params)) if (v && v.trim()) qs.set(k, v.trim());
  api.blob(`${path}${qs.size ? '?' + qs : ''}`).subscribe({
    next: (r) => { saveBlob(r.body as Blob, filename); done(null); },
    error: (e) => done(errorMessage(e)),
  });
}

/** Same as {@link downloadFile}; kept for the pages that download spreadsheets. */
export const downloadCsv = downloadFile;

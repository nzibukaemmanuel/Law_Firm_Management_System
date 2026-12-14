import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { provideRouter } from '@angular/router';
import { ClientImportPage } from './client-import';

describe('ClientImportPage', () => {
  it('only allows the real import after a successful check of the chosen file', () => {
    TestBed.configureTestingModule({ providers: [provideHttpClient(), provideHttpClientTesting(), provideRouter([])] });
    const ctl = TestBed.inject(HttpTestingController);
    const f = TestBed.createComponent(ClientImportPage);
    f.detectChanges();
    const buttons = () => [...f.nativeElement.querySelectorAll('button')] as HTMLButtonElement[];
    const importBtn = () => buttons().find((b) => b.textContent?.trim() === 'Import')!;
    expect(importBtn().disabled).toBe(true);

    const input = f.nativeElement.querySelector('input[type=file]') as HTMLInputElement;
    Object.defineProperty(input, 'files', { value: [new File(['x'], 'c.xlsx')] });
    input.dispatchEvent(new Event('change'));
    f.detectChanges();
    expect(importBtn().disabled).toBe(true); // chosen but not yet checked

    buttons().find((b) => b.textContent?.includes('Check file'))!.click();
    const req = ctl.expectOne('/api/v1/clients/import?dryRun=true');
    req.flush({ success: true, timestamp: 'x', data: { dryRun: true, total: 1, imported: 1, duplicates: 0, errors: 0,
      rows: [{ row: 2, outcome: 'WOULD_IMPORT', displayName: 'A B', message: 'Valid' }] } });
    f.detectChanges();
    expect(importBtn().disabled).toBe(false);
    expect(f.nativeElement.textContent).toContain('ready to import');
    ctl.verify();
  });
});

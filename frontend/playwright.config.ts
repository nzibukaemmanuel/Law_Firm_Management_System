import { defineConfig, devices } from '@playwright/test';

/**
 * Browser tests. They start the web app themselves and need no backend, so they only cover what a page does on its own.
 * Run: `npx playwright test` (the first time: `npx playwright install chromium`).
 */
export default defineConfig({
  testDir: './tests',
  fullyParallel: true,
  forbidOnly: !!process.env['CI'],
  retries: process.env['CI'] ? 2 : 0,
  workers: process.env['CI'] ? 1 : undefined,
  reporter: [['html', { open: 'never' }]],
  use: {
    baseURL: 'http://localhost:4210',
    trace: 'on-first-retry',
  },
  projects: [{ name: 'chromium', use: { ...devices['Desktop Chrome'] } }],
  webServer: {
    command: 'npx ng serve --port 4210',
    url: 'http://localhost:4210/login',
    reuseExistingServer: !process.env['CI'],
    timeout: 180_000,
  },
});

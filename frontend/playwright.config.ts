import { defineConfig, devices } from '@playwright/test';

/**
 * End-to-end tests (#22, #42). They run against the full real stack: Kafka, Redis, Postgres, the
 * engine and the gateway must already be running (locally: scripts/dev-up.ps1 plus the two jars; in
 * CI: the e2e job). Playwright starts the Angular dev server itself, or reuses one already on 4200.
 *
 * Locally the tests use the installed Microsoft Edge, so no browser download is needed; CI uses
 * Playwright's own Chromium.
 */
const ci = !!process.env['CI'];

export default defineConfig({
  testDir: './e2e',
  // Every test shares one live market, so run them one at a time
  fullyParallel: false,
  workers: 1,
  forbidOnly: ci,
  retries: ci ? 1 : 0,
  timeout: 60_000,
  expect: { timeout: 15_000 },
  reporter: ci ? [['github'], ['html', { open: 'never' }]] : [['list'], ['html', { open: 'never' }]],
  use: {
    baseURL: 'http://localhost:4200',
    viewport: { width: 1600, height: 1000 },
    trace: 'retain-on-failure',
    screenshot: 'only-on-failure',
  },
  projects: [
    {
      name: ci ? 'chromium' : 'msedge',
      use: ci ? { ...devices['Desktop Chrome'], viewport: { width: 1600, height: 1000 } } : { channel: 'msedge' },
    },
  ],
  webServer: {
    command: 'npm start -- --port 4200',
    url: 'http://localhost:4200',
    reuseExistingServer: !ci,
    timeout: 180_000,
  },
});

import { APIRequestContext, expect, Page } from '@playwright/test';

/** Opens the market watch and waits until the live feed is connected and prices are showing. */
export async function openMarketWatch(page: Page): Promise<void> {
  await page.goto('/');
  await expect(page.getByRole('status').filter({ hasText: 'Live' })).toBeVisible();
  await expect(page.locator('app-market-row').first()).toBeVisible();
  // At least one row on screen has a live last price (a dash means "no price yet")
  await expect
    .poll(async () => (await page.locator('app-market-row .cell.last').allInnerTexts()).some((t) => /\d/.test(t)))
    .toBe(true);
}

/** Where the tests call the API directly: the gateway's site if it differs from the app's (see playwright.config.ts). */
const api = process.env['E2E_API_URL'] ?? '';

/** The instrument with the most volume so far, so its book and chart have something to show. */
export async function busiestSymbol(request: APIRequestContext): Promise<string> {
  const instruments: { symbol: string }[] = await (await request.get(`${api}/api/instruments`)).json();
  const summary: { volume: number[] } = await (await request.get(`${api}/api/prices/summary`)).json();
  let best = 0;
  summary.volume.forEach((v, i) => {
    if (v > summary.volume[best]) {
      best = i;
    }
  });
  return instruments[best].symbol;
}

/** Symbols of the rows currently rendered in the market watch, top to bottom. */
export async function visibleSymbols(page: Page): Promise<string[]> {
  return (await page.locator('app-market-row .symbol-button').allInnerTexts()).map((s) => s.trim());
}

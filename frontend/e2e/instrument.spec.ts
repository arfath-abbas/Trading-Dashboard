import { expect, test } from '@playwright/test';
import { busiestSymbol, openMarketWatch } from './helpers';

test.describe('instrument page', () => {
  test('opens from the market watch and shows the chart and order book', async ({ page, request }) => {
    const symbol = await busiestSymbol(request);
    await openMarketWatch(page);
    await page.getByRole('searchbox', { name: 'Search symbol or name' }).fill(symbol);
    const row = page.locator('app-market-row').filter({ has: page.getByRole('button', { name: `Trade ${symbol}`, exact: true }) });
    await row.locator('.name-link').click();

    await expect(page).toHaveURL(new RegExp(`/instrument/${symbol}$`));
    await expect(page.locator('#instrument-title')).toContainText(symbol);
    // Lightweight Charts draws on canvas elements
    await expect(page.locator('app-price-chart canvas').first()).toBeAttached();
    // Live depth from the engine: both sides of the book have levels
    await expect(page.locator('app-order-book tr.level[data-side="buy"]').first()).toBeVisible();
    await expect(page.locator('app-order-book tr.level[data-side="sell"]').first()).toBeVisible();

    await page.getByRole('link', { name: 'Market watch' }).click();
    await expect(page).toHaveURL(/\/$/);
    await expect(page.locator('app-market-row').first()).toBeVisible();
  });
});

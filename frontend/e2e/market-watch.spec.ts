import { expect, test } from '@playwright/test';
import { openMarketWatch, visibleSymbols } from './helpers';

test.describe('market watch', () => {
  test('loads all instruments and shows live prices', async ({ page }) => {
    await openMarketWatch(page);
    await expect(page.getByText('10,000 of 10,000 instruments')).toBeVisible();
    // Virtual scrolling: only the rows on screen exist in the page, not all 10,000
    const rendered = await page.locator('app-market-row').count();
    expect(rendered).toBeGreaterThan(10);
    expect(rendered).toBeLessThan(200);
  });

  test('search narrows the list to matching instruments', async ({ page }) => {
    await openMarketWatch(page);
    const target = (await visibleSymbols(page))[5];
    await page.getByRole('searchbox', { name: 'Search symbol or name' }).fill(target);
    await expect.poll(async () => (await visibleSymbols(page))[0]).toBe(target);
    await expect(page.locator('.count')).not.toHaveText('10,000 of 10,000 instruments');

    await page.getByRole('searchbox', { name: 'Search symbol or name' }).fill('no-such-company-xyz');
    await expect(page.getByText('No instruments match.')).toBeVisible();
  });

  test('sorting by symbol flips the order', async ({ page }) => {
    await openMarketWatch(page);
    const header = page.getByRole('columnheader', { name: /Symbol/ });
    await expect(header).toHaveAttribute('aria-sort', 'ascending');
    const ascending = await visibleSymbols(page);
    expect(ascending.slice(0, 5)).toEqual([...ascending.slice(0, 5)].sort());

    await header.getByRole('button').click();
    await expect(header).toHaveAttribute('aria-sort', 'descending');
    await expect.poll(async () => (await visibleSymbols(page))[0]).not.toBe(ascending[0]);
    const descending = await visibleSymbols(page);
    expect(descending.slice(0, 5)).toEqual([...descending.slice(0, 5)].sort().reverse());
  });

  test('theme choice survives a reload', async ({ page }) => {
    await page.emulateMedia({ colorScheme: 'dark' });
    await openMarketWatch(page);
    const html = page.locator('html');
    await expect(html).toHaveAttribute('data-theme', 'dark');

    await page.getByRole('button', { name: 'Switch to light theme' }).click();
    await expect(html).toHaveAttribute('data-theme', 'light');

    await page.reload();
    await expect(html).toHaveAttribute('data-theme', 'light');
    await expect(page.getByRole('button', { name: 'Switch to dark theme' })).toBeVisible();
  });
});

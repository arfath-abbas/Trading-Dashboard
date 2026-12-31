import AxeBuilder from '@axe-core/playwright';
import { expect, Page, test } from '@playwright/test';
import { openMarketWatch } from './helpers';

/**
 * One guest session for the whole file: the gateway allows only a few new sessions per address per
 * hour (#39), so the steps share a page instead of each starting its own demo.
 */
test.describe.configure({ mode: 'serial' });

let page: Page;
let symbol: string;

const firstOrderRow = () => page.locator('app-order-list tbody tr').first();
const ticket = () => page.locator('app-order-ticket');
const field = (label: string) => ticket().locator('label.field', { hasText: label }).locator('input');

test.beforeAll(async ({ browser }) => {
  page = await (await browser.newContext()).newPage();
});

test.afterAll(async () => {
  await page.context().close();
});

test('start demo gives cash and starting holdings', async () => {
  await openMarketWatch(page);
  await page.getByRole('button', { name: 'Start demo' }).click();
  await expect(page.getByRole('heading', { name: 'Balances' })).toBeVisible();
  await expect(page.locator('.balances')).toContainText('$100,000.00');
  await expect(page.locator('app-trading-panel table.mini').first().locator('tbody tr')).toHaveCount(5);
});

test('a market buy fills', async () => {
  const row = page.locator('app-market-row .symbol-button').first();
  symbol = (await row.innerText()).trim();
  await row.click();
  await expect(ticket().locator('.ticket-symbol')).toHaveText(symbol);

  await ticket().locator('label', { hasText: 'Market' }).click();
  await field('Quantity').fill('5');
  await ticket().getByRole('button', { name: new RegExp(`Place buy order for ${symbol}`) }).click();

  await expect(firstOrderRow()).toContainText(symbol);
  await expect(firstOrderRow().locator('.status')).toHaveText('Filled');
});

test('a limit buy far below the market waits and can be cancelled', async () => {
  await ticket().locator('label', { hasText: 'Limit' }).first().click();
  const ask = Number(await field('Limit price').inputValue());
  expect(ask).toBeGreaterThan(0);
  // Half the current price: nobody will sell that low, so the order rests in the book
  await field('Limit price').fill(Math.max(0.01, ask / 2).toFixed(2));
  await field('Quantity').fill('2');
  await ticket().getByRole('button', { name: new RegExp(`Place buy order for ${symbol}`) }).click();

  await expect(firstOrderRow().locator('.status')).toHaveText('Open');
  await page.getByRole('button', { name: `Cancel buy order for ${symbol}` }).first().click();
  await expect(firstOrderRow().locator('.status')).toHaveText('Cancelled');
});

test('signed-in market watch has no accessibility violations', async () => {
  const results = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze();
  expect(results.violations.map((v) => `${v.id}: ${v.help} (${v.nodes.length})`)).toEqual([]);
});

import AxeBuilder from '@axe-core/playwright';
import { expect, Page, test } from '@playwright/test';
import { busiestSymbol, openMarketWatch } from './helpers';

/** Automated WCAG 2.1 AA checks (#23) on both pages in both themes. */
for (const theme of ['dark', 'light'] as const) {
  test.describe(`${theme} theme`, () => {
    test.beforeEach(async ({ page }) => {
      await page.addInitScript((t) => localStorage.setItem('td-theme', t), theme);
    });

    test('market watch has no accessibility violations', async ({ page }) => {
      await openMarketWatch(page);
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);
      await expectNoViolations(page);
    });

    test('instrument page has no accessibility violations', async ({ page, request }) => {
      await page.goto(`/instrument/${await busiestSymbol(request)}`);
      await expect(page.locator('app-order-book tr.level').first()).toBeVisible();
      await expect(page.locator('html')).toHaveAttribute('data-theme', theme);
      await expectNoViolations(page);
    });
  });
}

async function expectNoViolations(page: Page): Promise<void> {
  const results = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze();
  expect(results.violations.map((v) => `${v.id}: ${v.help} (${v.nodes.map((n) => n.target.join(' ')).join(', ')})`)).toEqual([]);
}

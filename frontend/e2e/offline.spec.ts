import AxeBuilder from '@axe-core/playwright';
import { expect, test } from '@playwright/test';

/** What a visitor sees when the free server hosting the backend is down. */
for (const theme of ['dark', 'light'] as const) {
  test(`explains that the exchange is offline, in the ${theme} theme`, async ({ page }) => {
    await page.addInitScript((t) => localStorage.setItem('td-theme', t), theme);
    // The instrument list is the first thing the app asks for; make it fail like an unreachable server
    await page.route('**/api/instruments', (route) => route.abort('connectionrefused'));

    await page.goto('/');

    const notice = page.getByRole('status').filter({ hasText: 'offline right now' });
    await expect(notice).toBeVisible();
    await expect(notice.getByRole('link', { name: 'Run it yourself in two minutes' })).toHaveAttribute(
      'href',
      'https://github.com/arfath-abbas/Trading-Dashboard#run-locally',
    );
    // The recording is bundled with the app, so it shows even though the backend is down
    await expect(notice.getByRole('img')).toBeVisible();
    await expect.poll(() => notice.getByRole('img').evaluate((img: HTMLImageElement) => img.naturalWidth)).toBeGreaterThan(0);

    const results = await new AxeBuilder({ page }).withTags(['wcag2a', 'wcag2aa', 'wcag21a', 'wcag21aa']).analyze();
    expect(results.violations.map((v) => `${v.id}: ${v.help} (${v.nodes.map((n) => n.target.join(' ')).join(', ')})`)).toEqual([]);
  });
}

test('does not show the notice when the backend is reachable', async ({ page }) => {
  await page.goto('/');
  await expect(page.locator('app-market-row').first()).toBeVisible();
  await expect(page.getByRole('status').filter({ hasText: 'offline right now' })).toHaveCount(0);
});

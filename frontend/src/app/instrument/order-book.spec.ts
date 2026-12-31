import { TestBed } from '@angular/core/testing';
import { OrderBook } from './order-book';

describe('OrderBook', () => {
  async function render(depth: unknown) {
    const fixture = TestBed.createComponent(OrderBook);
    fixture.componentRef.setInput('depth', depth);
    await fixture.whenStable();
    return fixture.nativeElement as HTMLElement;
  }

  it('says when the book has not arrived yet', async () => {
    expect((await render(null)).textContent).toContain('Waiting for the order book');
  });

  it('shows sells above the spread (best lowest nearest it) and buys below, with depth bars', async () => {
    const page = await render({
      symbol: 'NOVA',
      bids: [
        { priceCents: 9_990, quantity: 50, orders: 2 },
        { priceCents: 9_980, quantity: 200, orders: 1 },
      ],
      asks: [
        { priceCents: 10_010, quantity: 100, orders: 1 },
        { priceCents: 10_020, quantity: 25, orders: 3 },
      ],
      asOf: '2026-12-31T10:00:00Z',
    });

    const rows = [...page.querySelectorAll('tbody tr')].map((r) =>
      [...r.querySelectorAll('td')].map((cell) => cell.textContent?.trim()).join(' '),
    );
    expect(rows).toEqual([
      'Sell 100.20 25 3',
      'Sell 100.10 100 1',
      'Spread 0.20',
      'Buy 99.90 50 2',
      'Buy 99.80 200 1',
    ]);
    const largest = page.querySelectorAll('tr.level')[3] as HTMLElement;
    expect(largest.style.getPropertyValue('--fill')).toBe('100%');
  });

  it('copes with an empty side', async () => {
    const page = await render({ symbol: 'NOVA', bids: [], asks: [], asOf: '2026-12-31T10:00:00Z' });

    expect(page.textContent).toContain('No sellers');
    expect(page.textContent).toContain('No buyers');
    expect(page.textContent).toContain('Spread \u2013');
  });
});

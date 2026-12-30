// Number formatting for the market watch. One shared Intl.NumberFormat per style, because
// thousands of cells are formatted every second and creating formatters is slow.

const priceFormat = new Intl.NumberFormat('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });
const countFormat = new Intl.NumberFormat('en-US', { maximumFractionDigits: 0 });
const percentFormat = new Intl.NumberFormat('en-US', { minimumFractionDigits: 2, maximumFractionDigits: 2 });

/** 10250 → "102.50"; 0 (nobody offering / unknown) → "–". */
export function formatPrice(cents: number): string {
  return cents > 0 ? priceFormat.format(cents / 100) : '\u2013';
}

/** 123456 → "$1,234.56". */
export function formatMoney(cents: number): string {
  return '$' + priceFormat.format(cents / 100);
}

/** Profit/loss with arrow and sign: "▲ +$12.30", "▼ −$4.00", "$0.00". */
export function formatProfit(cents: number): string {
  const text = '$' + priceFormat.format(Math.abs(cents) / 100);
  if (cents === 0) {
    return text;
  }
  return cents > 0 ? `\u25B2 +${text}` : `\u25BC \u2212${text}`;
}

/** 1200 → "1,200". */
export function formatCount(value: number): string {
  return countFormat.format(value);
}

/** Change from the start price as a fraction: 0.0123 for +1.23%. Null if either price is unknown. */
export function changeFraction(lastCents: number, startCents: number): number | null {
  return lastCents > 0 && startCents > 0 ? (lastCents - startCents) / startCents : null;
}

/**
 * +0.0123 → "▲ 1.23%", -0.005 → "▼ 0.50%", 0 → "0.00%". The arrow and sign carry the direction,
 * so it never depends on colour alone (#23).
 */
export function formatChange(fraction: number | null): string {
  if (fraction === null) {
    return '\u2013';
  }
  const text = percentFormat.format(Math.abs(fraction) * 100) + '%';
  if (text === '0.00%') {
    return text;
  }
  return fraction > 0 ? `\u25B2 +${text}` : `\u25BC \u2212${text}`;
}

/** "up", "down" or "flat", for colouring a change. */
export function direction(fraction: number | null): 'up' | 'down' | 'flat' {
  if (fraction === null || Math.abs(fraction) < 0.00005) {
    return 'flat';
  }
  return fraction > 0 ? 'up' : 'down';
}

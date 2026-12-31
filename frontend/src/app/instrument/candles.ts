import { Candle } from '../market/market.models';

export const CANDLE_SECONDS = 60;

/**
 * Adds a live trade to one-minute candles: extends the last candle if the trade falls in its
 * minute, otherwise starts a new one. Returns a new array (the input isn't changed).
 *
 * @param volume shares traded since the previous update
 */
export function applyTrade(candles: readonly Candle[], priceCents: number, volume: number, nowSeconds: number): Candle[] {
  const minute = Math.floor(nowSeconds / CANDLE_SECONDS) * CANDLE_SECONDS;
  const last = candles.at(-1);
  if (last && last.time > minute) {
    return [...candles]; // our clock is behind the server's; ignore rather than draw backwards
  }
  if (last && last.time === minute) {
    return [
      ...candles.slice(0, -1),
      {
        ...last,
        highCents: Math.max(last.highCents, priceCents),
        lowCents: Math.min(last.lowCents, priceCents),
        closeCents: priceCents,
        volume: last.volume + volume,
      },
    ];
  }
  return [
    ...candles,
    { time: minute, openCents: priceCents, highCents: priceCents, lowCents: priceCents, closeCents: priceCents, volume },
  ];
}

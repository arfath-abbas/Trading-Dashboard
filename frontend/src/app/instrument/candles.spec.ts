import { Candle } from '../market/market.models';
import { applyTrade } from './candles';

const MINUTE = 1_798_000_020; // 10:00:00 UTC on some day, a whole minute

describe('applyTrade', () => {
  const candle: Candle = { time: MINUTE, openCents: 100, highCents: 110, lowCents: 95, closeCents: 105, volume: 10 };

  it('extends the current minute', () => {
    const next = applyTrade([candle], 120, 4, MINUTE + 30);

    expect(next).toEqual([{ ...candle, highCents: 120, closeCents: 120, volume: 14 }]);
    expect(candle.closeCents).toBe(105);
  });

  it('records a new low', () => {
    expect(applyTrade([candle], 90, 1, MINUTE + 59)[0].lowCents).toBe(90);
  });

  it('starts a new candle in a new minute', () => {
    const next = applyTrade([candle], 108, 2, MINUTE + 61);

    expect(next).toHaveLength(2);
    expect(next[1]).toEqual({ time: MINUTE + 60, openCents: 108, highCents: 108, lowCents: 108, closeCents: 108, volume: 2 });
  });

  it('starts the first candle when there are none', () => {
    expect(applyTrade([], 50, 0, MINUTE + 5)).toHaveLength(1);
  });

  it('ignores trades that seem older than the last candle', () => {
    expect(applyTrade([candle], 999, 1, MINUTE - 120)).toEqual([candle]);
  });
});

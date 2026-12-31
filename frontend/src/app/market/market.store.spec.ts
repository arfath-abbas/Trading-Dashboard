import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { computed } from '@angular/core';
import { TestBed } from '@angular/core/testing';
import { PriceSummary } from './market.models';
import { FRAME_SCHEDULER, MarketStore, MAX_WATCHED_SYMBOLS, nextRowState } from './market.store';
import { PriceStreamService, reconnectDelayMs } from './price-stream.service';
import { ARCO, FakePriceStream, ManualFrames, NOVA, priceRow, ZETA } from './testing';

const INSTRUMENTS = [ARCO, NOVA, ZETA]; // sorted by symbol, like the real list

function summary(last: number[], volume: number[]): PriceSummary {
  return {
    lastPriceCents: last,
    bestBidCents: last.map((p) => p - 1),
    bestAskCents: last.map((p) => p + 1),
    volume,
  };
}

describe('nextRowState', () => {
  it('records which way the price moved and counts live changes', () => {
    const first = nextRowState(null, priceRow('NOVA', 100));
    expect(first.tick).toBeNull();
    expect(first.version).toBe(0);

    const up = nextRowState(first, priceRow('NOVA', 105));
    expect(up.tick).toBe('up');
    expect(up.version).toBe(1);

    const quoteOnly = nextRowState(up, priceRow('NOVA', 105, { bestBidCents: 90 }));
    expect(quoteOnly.version).toBe(1);
    expect(quoteOnly.bestBidCents).toBe(90);

    const down = nextRowState(quoteOnly, priceRow('NOVA', 101));
    expect(down.tick).toBe('down');
    expect(down.version).toBe(2);
  });
});

describe('reconnectDelayMs', () => {
  it('doubles from 1 s up to a 30 s cap', () => {
    expect([1, 2, 3, 4, 5, 6, 10].map(reconnectDelayMs)).toEqual([1000, 2000, 4000, 8000, 16000, 30000, 30000]);
  });
});

describe('MarketStore', () => {
  let stream: FakePriceStream;
  let frames: ManualFrames;
  let http: HttpTestingController;
  let store: InstanceType<typeof MarketStore>;

  beforeEach(() => {
    stream = new FakePriceStream();
    frames = new ManualFrames();
    TestBed.configureTestingModule({
      providers: [
        provideHttpClient(),
        provideHttpClientTesting(),
        { provide: PriceStreamService, useValue: stream },
        { provide: FRAME_SCHEDULER, useValue: frames.schedule },
      ],
    });
    http = TestBed.inject(HttpTestingController);
    store = TestBed.inject(MarketStore);
  });

  afterEach(() => http.verify());

  function start(prices = summary([2_100, 10_000, 450], [10, 300, 20])): void {
    store.start();
    http.expectOne('/api/instruments').flush(INSTRUMENTS);
    http.expectOne('/api/prices/summary').flush(prices);
  }

  it('a row asked for before the instruments load still updates once they do', () => {
    const early = TestBed.runInInjectionContext(() => computed(() => store.rowFor('NOVA')()?.lastPriceCents ?? null));
    expect(early()).toBeNull();

    start();

    expect(early()).toBe(10_000);
  });

  it('loads instruments and fills every row from the price summary', () => {
    start();

    expect(store.totalInstruments()).toBe(3);
    expect(store.rowFor('NOVA')()?.lastPriceCents).toBe(10_000);
    expect(store.rowFor('ZETA')()?.volume).toBe(20);
    expect(stream.connected).toBe(true);
  });

  it('leaves rows empty that the summary does not know yet', () => {
    start(summary([0, 10_000, 0], [0, 1, 0]));

    expect(store.rowFor('ARCO')()).toBeNull();
  });

  it('applies live updates together on the next frame', () => {
    start();

    stream.messages.next({ type: 'updates', prices: [priceRow('NOVA', 10_100)] });
    stream.messages.next({ type: 'updates', prices: [priceRow('NOVA', 10_200), priceRow('ZETA', 460)] });

    expect(frames.pending).toBe(1);
    expect(store.rowFor('NOVA')()?.lastPriceCents).toBe(10_000);

    frames.run();

    expect(store.rowFor('NOVA')()?.lastPriceCents).toBe(10_200);
    expect(store.rowFor('NOVA')()?.tick).toBe('up');
    expect(store.rowFor('ZETA')()?.tick).toBe('up');
  });

  it('filters by text in symbol or name, and by sector', () => {
    start();

    store.setSearch('robot');
    expect(store.visible().map((i) => i.symbol)).toEqual(['NOVA']);

    store.setSearch('a');
    store.setSector('Energy');
    expect(store.visible().map((i) => i.symbol)).toEqual(['ZETA']);

    store.setSector(null);
    store.setSearch('');
    expect(store.visible()).toHaveLength(3);
  });

  it('sorts text columns A to Z first and number columns highest first', () => {
    start();

    store.toggleSort('name');
    expect(store.visible().map((i) => i.symbol)).toEqual(['ARCO', 'NOVA', 'ZETA']);
    store.toggleSort('name');
    expect(store.visible().map((i) => i.symbol)).toEqual(['ZETA', 'NOVA', 'ARCO']);

    store.toggleSort('volume');
    expect(store.sortDirection()).toBe('desc');
    expect(store.visible().map((i) => i.symbol)).toEqual(['NOVA', 'ZETA', 'ARCO']);
  });

  it('sorts by change from the start price', () => {
    // ARCO +5%, NOVA 0%, ZETA -10%
    start();

    store.toggleSort('change');

    expect(store.visible().map((i) => i.symbol)).toEqual(['ARCO', 'NOVA', 'ZETA']);
  });

  it('does not reorder on every live tick, only when re-sorted', () => {
    start();
    store.toggleSort('last');
    expect(store.visible()[0].symbol).toBe('NOVA');

    stream.messages.next({ type: 'updates', prices: [priceRow('ZETA', 50_000)] });
    frames.run();
    expect(store.visible()[0].symbol).toBe('NOVA');

    store.resort();
    expect(store.visible()[0].symbol).toBe('ZETA');
  });

  it('watches only new symbol lists, capped at the gateway limit', () => {
    store.watch(['NOVA', 'ZETA']);
    store.watch(['NOVA', 'ZETA']);
    store.watch(Array.from({ length: 300 }, (_, i) => `S${i}`));

    expect(stream.watched).toHaveLength(2);
    expect(stream.watched[1]).toHaveLength(MAX_WATCHED_SYMBOLS);
  });

  it('tracks whether the connection is live', () => {
    start();
    expect(store.connection()).toBe('connecting');

    stream.events.next({ kind: 'open' });
    expect(store.connection()).toBe('live');

    stream.events.next({ kind: 'closed' });
    expect(store.connection()).toBe('reconnecting');
  });

  it('shows an error when instruments cannot be loaded', () => {
    store.start();
    http.expectOne('/api/instruments').flush('down', { status: 503, statusText: 'Service Unavailable' });

    expect(store.error()).toContain('Could not load instruments');
  });

  it('still streams prices when the summary fails', () => {
    store.start();
    http.expectOne('/api/instruments').flush(INSTRUMENTS);
    http.expectOne('/api/prices/summary').flush('down', { status: 503, statusText: 'Service Unavailable' });

    stream.messages.next({ type: 'snapshot', prices: [priceRow('NOVA', 10_050)] });
    frames.run();

    expect(store.rowFor('NOVA')()?.lastPriceCents).toBe(10_050);
  });

  it('starts only once', () => {
    store.start();
    store.start();
    http.expectOne('/api/instruments').flush(INSTRUMENTS);
    http.expectOne('/api/prices/summary').flush(summary([1, 1, 1], [0, 0, 0]));
  });
});

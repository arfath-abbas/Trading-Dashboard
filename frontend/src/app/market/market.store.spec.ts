import { provideHttpClient } from '@angular/common/http';
import { HttpTestingController, provideHttpClientTesting } from '@angular/common/http/testing';
import { TestBed } from '@angular/core/testing';
import { PriceRow } from './market.models';
import { INTERIM_VISIBLE_ROWS, MarketStore, mergePrices } from './market.store';
import { PriceStreamService, reconnectDelayMs } from './price-stream.service';
import { FakePriceStream, NOVA } from './testing';

const row = (symbol: string, lastPriceCents: number): PriceRow => ({
  symbol,
  lastPriceCents,
  lastQuantity: 1,
  volume: 1,
  tradeCount: 1,
  bestBidCents: lastPriceCents - 1,
  bestAskCents: lastPriceCents + 1,
  asOf: '2026-12-30T10:00:00Z',
});

describe('mergePrices', () => {
  it('replaces rows by symbol and keeps the others', () => {
    const current = { NOVA: row('NOVA', 100), ZETA: row('ZETA', 200) };

    const next = mergePrices(current, { type: 'updates', prices: [row('NOVA', 150)] });

    expect(next).toEqual({ NOVA: row('NOVA', 150), ZETA: row('ZETA', 200) });
    expect(current.NOVA.lastPriceCents).toBe(100);
  });

  it('returns the same object for an empty batch', () => {
    const current = { NOVA: row('NOVA', 100) };
    expect(mergePrices(current, { type: 'updates', prices: [] })).toBe(current);
  });
});

describe('reconnectDelayMs', () => {
  it('doubles from 1 s up to a 30 s cap', () => {
    expect([1, 2, 3, 4, 5, 6, 10].map(reconnectDelayMs)).toEqual([1000, 2000, 4000, 8000, 16000, 30000, 30000]);
  });
});

describe('MarketStore', () => {
  let stream: FakePriceStream;
  let http: HttpTestingController;
  let store: InstanceType<typeof MarketStore>;

  beforeEach(() => {
    stream = new FakePriceStream();
    TestBed.configureTestingModule({
      providers: [provideHttpClient(), provideHttpClientTesting(), { provide: PriceStreamService, useValue: stream }],
    });
    http = TestBed.inject(HttpTestingController);
    store = TestBed.inject(MarketStore);
  });

  afterEach(() => http.verify());

  it('loads instruments, subscribes to their symbols and applies live prices', () => {
    store.start();
    http.expectOne('/api/instruments').flush([NOVA]);

    expect(stream.subscribedSymbols).toEqual(['NOVA']);
    expect(store.rows()).toEqual([{ ...NOVA, price: null }]);

    stream.messages.next({ type: 'updates', prices: [row('NOVA', 10_250)] });

    expect(store.rows()[0].price?.lastPriceCents).toBe(10_250);
  });

  it('tracks whether the connection is live', () => {
    store.start();
    http.expectOne('/api/instruments').flush([NOVA]);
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

  it('shows and subscribes to only the first rows of a long list', () => {
    const many = Array.from({ length: INTERIM_VISIBLE_ROWS + 50 }, (_, i) => ({ ...NOVA, symbol: `S${i}` }));

    store.start();
    http.expectOne('/api/instruments').flush(many);

    expect(store.rows().length).toBe(INTERIM_VISIBLE_ROWS);
    expect(store.totalInstruments()).toBe(INTERIM_VISIBLE_ROWS + 50);
    expect(stream.subscribedSymbols?.length).toBe(INTERIM_VISIBLE_ROWS);
  });

  it('starts only once', () => {
    store.start();
    store.start();
    http.expectOne('/api/instruments').flush([NOVA]);
  });
});

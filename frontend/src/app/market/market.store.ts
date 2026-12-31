import { HttpClient } from '@angular/common/http';
import {
  computed,
  DestroyRef,
  inject,
  InjectionToken,
  Signal,
  signal,
  untracked,
  WritableSignal,
} from '@angular/core';
import { patchState, signalStore, withComputed, withMethods, withProps, withState } from '@ngrx/signals';
import { catchError, EMPTY, interval, Subscription, switchMap } from 'rxjs';
import { changeFraction } from './format';
import {
  ConnectionStatus,
  Instrument,
  LIVE_SORT_KEYS,
  PriceRow,
  PricesMessage,
  PriceSummary,
  RowState,
  SortDirection,
  SortKey,
} from './market.models';
import { PriceStreamService } from './price-stream.service';

/** Runs a callback before the next screen repaint. Swapped for an immediate one in tests. */
export const FRAME_SCHEDULER = new InjectionToken<(callback: () => void) => void>('FRAME_SCHEDULER', {
  providedIn: 'root',
  factory: () => (callback) => requestAnimationFrame(() => callback()),
});

/** The gateway refuses more than 200 symbols per browser. */
export const MAX_WATCHED_SYMBOLS = 200;

/** While sorted by a live column, refresh all prices and re-sort this often (rows don't jump on every tick). */
export const LIVE_SORT_REFRESH_MS = 5_000;

interface MarketState {
  instruments: Instrument[];
  connection: ConnectionStatus;
  error: string | null;
  search: string;
  sector: string | null;
  sortKey: SortKey;
  sortDirection: SortDirection;
  /** Bumped to re-sort by the latest live values. */
  sortVersion: number;
}

const initialState: MarketState = {
  instruments: [],
  connection: 'connecting',
  error: null,
  search: '',
  sector: null,
  sortKey: 'symbol',
  sortDirection: 'asc',
  sortVersion: 0,
};

/** New row state after a live update: remembers which way the last price moved, for the flash. */
export function nextRowState(previous: RowState | null, row: PriceRow): RowState {
  const moved = previous !== null && row.lastPriceCents !== previous.lastPriceCents;
  return {
    lastPriceCents: row.lastPriceCents,
    bestBidCents: row.bestBidCents,
    bestAskCents: row.bestAskCents,
    volume: row.volume,
    tick: moved ? (row.lastPriceCents > previous.lastPriceCents ? 'up' : 'down') : (previous?.tick ?? null),
    version: moved ? previous.version + 1 : (previous?.version ?? 0),
  };
}

function sortValue(key: SortKey, instrument: Instrument, state: RowState | null): number | string {
  switch (key) {
    case 'symbol':
      return instrument.symbol;
    case 'name':
      return instrument.name;
    case 'sector':
      return instrument.sector;
    case 'bid':
      return state?.bestBidCents ?? 0;
    case 'ask':
      return state?.bestAskCents ?? 0;
    case 'last':
      return state?.lastPriceCents ?? 0;
    case 'volume':
      return state?.volume ?? 0;
    case 'change':
      return changeFraction(state?.lastPriceCents ?? 0, instrument.startPriceCents) ?? -Infinity;
  }
}

/**
 * Market watch state (#12, #20): all 10,000 instruments, filtering and sorting, and live prices.
 *
 * Each instrument's prices live in their own signal, so a price change redraws only that row.
 * Incoming updates are buffered and applied together once per screen frame. Only the rows on
 * screen are streamed live ({@link watch}); a compact summary of all prices is loaded at start and,
 * while sorted by a live column, every {@link LIVE_SORT_REFRESH_MS}.
 */
export const MarketStore = signalStore(
  { providedIn: 'root' },
  withState(initialState),
  withProps(() => ({
    _rows: new Map<string, WritableSignal<RowState | null>>(),
    _pending: new Map<string, PriceRow>(),
    _frame: { scheduled: false },
    _watched: { key: '', rows: [] as string[], extra: [] as string[] },
  })),
  withComputed((store) => ({
    totalInstruments: computed(() => store.instruments().length),
    sectors: computed(() => [...new Set(store.instruments().map((i) => i.sector))].sort()),
    /** Instruments after filtering and sorting: the rows of the table, in order. */
    visible: computed<Instrument[]>(() => {
      const query = store.search().trim().toLowerCase();
      const sector = store.sector();
      let rows = store.instruments();
      if (query || sector) {
        rows = rows.filter(
          (i) =>
            (!sector || i.sector === sector) &&
            (!query || i.symbol.toLowerCase().includes(query) || i.name.toLowerCase().includes(query)),
        );
      }
      const key = store.sortKey();
      const factor = store.sortDirection() === 'asc' ? 1 : -1;
      store.sortVersion();
      if (key === 'symbol' && factor === 1) {
        return rows; // the list already comes sorted by symbol
      }
      // Live values are read without tracking: re-sorting happens on sortVersion, not on every tick
      return untracked(() => {
        const values = new Map(rows.map((i) => [i.symbol, sortValue(key, i, store._rows.get(i.symbol)?.() ?? null)]));
        return [...rows].sort((a, b) => {
          const va = values.get(a.symbol)!;
          const vb = values.get(b.symbol)!;
          const order = va < vb ? -1 : va > vb ? 1 : a.symbol < b.symbol ? -1 : 1;
          return factor * order;
        });
      });
    }),
  })),
  withMethods(
    (
      store,
      http = inject(HttpClient),
      stream = inject(PriceStreamService),
      scheduleFrame = inject(FRAME_SCHEDULER),
      destroyRef = inject(DestroyRef),
    ) => {
      let running: Subscription | null = null;
      destroyRef.onDestroy(() => running?.unsubscribe());
      const empty = signal<RowState | null>(null).asReadonly();

      const flush = (): void => {
        store._frame.scheduled = false;
        for (const [symbol, row] of store._pending) {
          const state = store._rows.get(symbol);
          state?.set(nextRowState(state(), row));
        }
        store._pending.clear();
      };

      const applyPrices = (message: PricesMessage): void => {
        for (const row of message.prices) {
          store._pending.set(row.symbol, row);
        }
        if (!store._frame.scheduled && store._pending.size > 0) {
          store._frame.scheduled = true;
          scheduleFrame(flush);
        }
      };

      /** Fills rows from the all-prices summary. Doesn't flash: these aren't live ticks. */
      const applySummary = (summary: PriceSummary): void => {
        store.instruments().forEach((instrument, i) => {
          const state = store._rows.get(instrument.symbol);
          const last = summary.lastPriceCents[i] ?? 0;
          if (!state || last === 0) {
            return;
          }
          const previous = state();
          state.set({
            lastPriceCents: last,
            bestBidCents: summary.bestBidCents[i] ?? 0,
            bestAskCents: summary.bestAskCents[i] ?? 0,
            volume: summary.volume[i] ?? 0,
            tick: previous?.tick ?? null,
            version: previous?.version ?? 0,
          });
        });
      };

      const resort = (): void => patchState(store, { sortVersion: store.sortVersion() + 1 });

      /** Extra symbols first, so they're never cut off by the gateway's 200-symbol limit. */
      const updateWatched = (): void => {
        const merged = [...new Set([...store._watched.extra, ...store._watched.rows])].slice(0, MAX_WATCHED_SYMBOLS);
        const key = merged.join(',');
        if (key !== store._watched.key) {
          store._watched.key = key;
          stream.watch(merged);
        }
      };

      /** Loads all prices and re-sorts; failures are ignored (live updates still fill the rows on screen). */
      const refreshAll = () =>
        http.get<PriceSummary>('/api/prices/summary').pipe(
          catchError(() => EMPTY),
        );

      const onSummary = (summary: PriceSummary): void => {
        applySummary(summary);
        resort();
      };

      return {
        /**
         * The row's live state; null until its first price arrives. Reads the instrument list too,
         * so a computed that asks before the instruments have loaded is re-run once they have
         * (otherwise it would stay tied to the empty placeholder).
         */
        rowFor(symbol: string): Signal<RowState | null> {
          store.instruments();
          return store._rows.get(symbol)?.asReadonly() ?? empty;
        },

        /** Buffers a snapshot or batch of updates; applied together before the next repaint. */
        applyPrices,

        applySummary,

        /** Streams live updates for these symbols (the rows on screen), plus those from {@link watchAlso}. */
        watch(symbols: string[]): void {
          store._watched.rows = symbols;
          updateWatched();
        },

        /** Also streams these symbols wherever the table is scrolled (e.g. the guest's holdings). */
        watchAlso(symbols: string[]): void {
          store._watched.extra = symbols;
          updateWatched();
        },

        setSearch(search: string): void {
          patchState(store, { search });
        },

        setSector(sector: string | null): void {
          patchState(store, { sector: sector || null });
        },

        /** Same column: flip direction. New column: text columns A→Z, number columns highest first. */
        toggleSort(key: SortKey): void {
          if (store.sortKey() === key) {
            patchState(store, { sortDirection: store.sortDirection() === 'asc' ? 'desc' : 'asc' });
          } else {
            patchState(store, { sortKey: key, sortDirection: LIVE_SORT_KEYS.includes(key) ? 'desc' : 'asc' });
          }
        },

        /** Re-sorts by the latest known live values. */
        resort,

        /** Loads instruments and all prices, then streams live updates. Calling it again does nothing. */
        start(): void {
          if (running) {
            return;
          }
          const subscriptions = new Subscription();
          running = subscriptions;
          subscriptions.add(
            stream.connectionEvents.subscribe((event) =>
              patchState(store, { connection: event.kind === 'open' ? 'live' : 'reconnecting' }),
            ),
          );
          subscriptions.add(
            http.get<Instrument[]>('/api/instruments').subscribe({
              next: (instruments) => {
                for (const instrument of instruments) {
                  if (!store._rows.has(instrument.symbol)) {
                    store._rows.set(instrument.symbol, signal<RowState | null>(null));
                  }
                }
                patchState(store, { instruments, error: null });
                subscriptions.add(refreshAll().subscribe(onSummary));
                subscriptions.add(stream.connect().subscribe(applyPrices));
                subscriptions.add(
                  interval(LIVE_SORT_REFRESH_MS)
                    .pipe(switchMap(() => (LIVE_SORT_KEYS.includes(store.sortKey()) ? refreshAll() : EMPTY)))
                    .subscribe(onSummary),
                );
              },
              error: () => patchState(store, { error: 'Could not load instruments. Is the gateway running?' }),
            }),
          );
        },
      };
    },
  ),
);

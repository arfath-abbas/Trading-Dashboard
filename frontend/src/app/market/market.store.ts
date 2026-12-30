import { HttpClient } from '@angular/common/http';
import { computed, DestroyRef, inject } from '@angular/core';
import { patchState, signalStore, withComputed, withMethods, withState } from '@ngrx/signals';
import { Subscription, switchMap, tap } from 'rxjs';
import { ConnectionStatus, Instrument, MarketRow, PriceRow, PricesMessage } from './market.models';
import { PriceStreamService } from './price-stream.service';

interface MarketState {
  instruments: Instrument[];
  /** Latest row per symbol. */
  prices: Record<string, PriceRow>;
  connection: ConnectionStatus;
  error: string | null;
}

const initialState: MarketState = {
  instruments: [],
  prices: {},
  connection: 'connecting',
  error: null,
};

/** Merges a snapshot or batch of updates into the latest rows. Returns a new object. */
export function mergePrices(current: Record<string, PriceRow>, message: PricesMessage): Record<string, PriceRow> {
  if (message.prices.length === 0) {
    return current;
  }
  const next = { ...current };
  for (const row of message.prices) {
    next[row.symbol] = row;
  }
  return next;
}

/**
 * Until the virtual-scroll table (milestone 5) only the first rows are shown and subscribed to;
 * subscribing to all 10,000 would also exceed the gateway's per-browser limit.
 */
export const INTERIM_VISIBLE_ROWS = 100;

/** Market watch state: the instrument list plus live prices from the WebSocket. */
export const MarketStore = signalStore(
  { providedIn: 'root' },
  withState(initialState),
  withComputed(({ instruments, prices }) => ({
    rows: computed<MarketRow[]>(() => {
      const latest = prices();
      return instruments()
        .slice(0, INTERIM_VISIBLE_ROWS)
        .map((instrument) => ({ ...instrument, price: latest[instrument.symbol] ?? null }));
    }),
    totalInstruments: computed(() => instruments().length),
  })),
  withMethods((store, http = inject(HttpClient), stream = inject(PriceStreamService), destroyRef = inject(DestroyRef)) => {
    let running: Subscription | null = null;
    destroyRef.onDestroy(() => running?.unsubscribe());

    const applyPrices = (message: PricesMessage): void =>
      patchState(store, { prices: mergePrices(store.prices(), message) });

    return {
      applyPrices,

      /** Loads the instruments, then streams their prices. Calling it again does nothing. */
      start(): void {
        if (running) {
          return;
        }
        running = stream.connectionEvents.subscribe((event) =>
          patchState(store, { connection: event.kind === 'open' ? 'live' : 'reconnecting' }),
        );
        running.add(
          http
            .get<Instrument[]>('/api/instruments')
            .pipe(
              tap((instruments) => patchState(store, { instruments, error: null })),
              switchMap((instruments) =>
                stream.prices(instruments.slice(0, INTERIM_VISIBLE_ROWS).map((i) => i.symbol)),
              ),
            )
            .subscribe({
              next: applyPrices,
              error: () => patchState(store, { error: 'Could not load instruments. Is the gateway running?' }),
            }),
        );
      },
    };
  }),
);

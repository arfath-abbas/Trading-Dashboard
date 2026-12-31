import { HttpClient } from '@angular/common/http';
import { Component, computed, DestroyRef, effect, inject, input, OnInit, signal, untracked } from '@angular/core';
import { takeUntilDestroyed } from '@angular/core/rxjs-interop';
import { Title } from '@angular/platform-browser';
import { RouterLink } from '@angular/router';
import { changeFraction, direction, formatChange, formatCount, formatPrice } from '../market/format';
import { BookDepth, Candle } from '../market/market.models';
import { MarketStore } from '../market/market.store';
import { PriceStreamService } from '../market/price-stream.service';
import { TradingPanel } from '../trading/trading-panel';
import { TradingStore } from '../trading/trading.store';
import { applyTrade } from './candles';
import { OrderBook } from './order-book';
import { PriceChart } from './price-chart';

/** Minutes of history loaded for the chart. */
export const CHART_MINUTES = 240;

/**
 * One instrument (#21, #40): live price header, a candlestick chart (history from the server, then
 * extended live from each price change), the live order book, and the trading panel with this
 * instrument already picked in the order ticket.
 */
@Component({
  selector: 'app-instrument-page',
  imports: [RouterLink, PriceChart, OrderBook, TradingPanel],
  templateUrl: './instrument-page.html',
  styleUrl: './instrument-page.scss',
})
export class InstrumentPage implements OnInit {
  /** From the route, /instrument/:symbol. */
  readonly symbol = input.required<string>();

  protected readonly market = inject(MarketStore);
  private readonly trading = inject(TradingStore);
  private readonly stream = inject(PriceStreamService);
  private readonly http = inject(HttpClient);
  private readonly title = inject(Title);

  protected readonly instrument = computed(() => this.market.instruments().find((i) => i.symbol === this.symbol()));
  private readonly row = computed(() => this.market.rowFor(this.symbol())());

  protected readonly candles = signal<Candle[]>([]);
  protected readonly candlesLoaded = signal(false);
  protected readonly depth = signal<BookDepth | null>(null);

  protected readonly last = computed(() => formatPrice(this.row()?.lastPriceCents ?? 0));
  protected readonly bid = computed(() => formatPrice(this.row()?.bestBidCents ?? 0));
  protected readonly ask = computed(() => formatPrice(this.row()?.bestAskCents ?? 0));
  protected readonly volume = computed(() => formatCount(this.row()?.volume ?? 0));
  private readonly change = computed(() =>
    changeFraction(this.row()?.lastPriceCents ?? 0, this.instrument()?.startPriceCents ?? 0),
  );
  protected readonly changeText = computed(() => formatChange(this.change()));
  protected readonly changeDirection = computed(() => direction(this.change()));

  /** The live tick last added to the chart, so each change is added once. */
  private seen = { symbol: '', version: -1, volume: 0 };

  constructor() {
    const destroyRef = inject(DestroyRef);

    // New instrument: pick it in the order ticket, follow its order book and load its chart
    effect(() => {
      const symbol = this.symbol();
      untracked(() => this.open(symbol));
    });

    // Each live last-price change extends the chart
    effect(() => {
      const state = this.row();
      const symbol = this.symbol();
      if (!state) {
        return;
      }
      untracked(() => {
        if (this.seen.symbol !== symbol || this.seen.version < 0) {
          this.seen = { symbol, version: state.version, volume: state.volume };
          return;
        }
        if (state.version > this.seen.version && this.candlesLoaded()) {
          const traded = Math.max(0, state.volume - this.seen.volume);
          this.candles.update((c) => applyTrade(c, state.lastPriceCents, traded, Date.now() / 1000));
        }
        this.seen = { symbol, version: state.version, volume: state.volume };
      });
    });

    effect(() => {
      const name = this.instrument()?.name;
      this.title.setTitle(`${this.symbol()}${name ? ' · ' + name : ''} · Trading Dashboard`);
    });

    this.stream
      .depthMessages()
      .pipe(takeUntilDestroyed(destroyRef))
      .subscribe((message) => {
        if (message.symbol === this.symbol()) {
          this.depth.set(message.depth);
        }
      });
    destroyRef.onDestroy(() => this.stream.followDepth(null));
  }

  ngOnInit(): void {
    this.market.start();
  }

  private open(symbol: string): void {
    this.trading.select(symbol);
    this.depth.set(null);
    this.stream.followDepth(symbol);
    this.candles.set([]);
    this.candlesLoaded.set(false);
    this.seen = { symbol: '', version: -1, volume: 0 };
    this.http.get<Candle[]>(`/api/candles/${encodeURIComponent(symbol)}`, { params: { minutes: CHART_MINUTES } }).subscribe({
      next: (candles) => {
        this.candles.set(candles);
        this.candlesLoaded.set(true);
      },
      error: () => this.candlesLoaded.set(true), // draw live candles from now on
    });
  }
}

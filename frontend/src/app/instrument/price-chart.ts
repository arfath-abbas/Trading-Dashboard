import {
  afterNextRender,
  Component,
  DestroyRef,
  effect,
  ElementRef,
  inject,
  input,
  signal,
  untracked,
  viewChild,
} from '@angular/core';
import {
  CandlestickSeries,
  ColorType,
  createChart,
  HistogramSeries,
  IChartApi,
  ISeriesApi,
  UTCTimestamp,
} from 'lightweight-charts';
import { Candle } from '../market/market.models';
import { ThemeService } from '../theme/theme.service';

function canDrawCanvas(document: Document): boolean {
  try {
    return document.createElement('canvas').getContext('2d') !== null;
  } catch {
    return false;
  }
}

/**
 * Candlestick chart with volume bars, using TradingView Lightweight Charts (#21). Its licence asks
 * for credit to TradingView, so the library's attribution logo stays on (the default).
 *
 * The chart is created after the first render, follows its container's size, takes its colours
 * from the theme's design tokens (redrawn when the theme changes), and is removed with the page.
 * When only the last candle changed or one was added, it updates just that candle instead of
 * redrawing all of them.
 */
@Component({
  selector: 'app-price-chart',
  template: `
    <!-- Not role="img": the library puts its attribution link inside, and a link can't sit inside an image -->
    <p class="visually-hidden">{{ label() }}</p>
    <div #host class="chart"></div>
    @if (failed()) {
      <p class="chart-fallback">The chart can't be drawn in this browser.</p>
    }
  `,
  styles: `
    /* The canvas sits in an absolutely placed box, so resizing it can't change the size it follows
       (otherwise the library's ResizeObserver can loop and the browser reports an error) */
    :host { display: block; position: relative; min-height: 18rem; }
    .chart { position: absolute; inset: 0; }
    .chart-fallback { position: absolute; inset: 0; margin: 0; display: grid; place-items: center; color: var(--text-muted); }
  `,
})
export class PriceChart {
  readonly candles = input.required<readonly Candle[]>();
  /** What the chart shows, for screen readers. */
  readonly label = input('Price chart');

  private readonly host = viewChild.required<ElementRef<HTMLDivElement>>('host');
  private readonly theme = inject(ThemeService);
  private readonly ready = signal(false);
  protected readonly failed = signal(false);

  private chart: IChartApi | null = null;
  private priceSeries: ISeriesApi<'Candlestick'> | null = null;
  private volumeSeries: ISeriesApi<'Histogram'> | null = null;
  private drawn: { first: number; length: number } = { first: -1, length: 0 };

  constructor() {
    afterNextRender(() => this.create());
    inject(DestroyRef).onDestroy(() => this.chart?.remove());

    effect(() => {
      this.theme.theme();
      if (this.ready()) {
        untracked(() => this.applyColours());
      }
    });

    effect(() => {
      const candles = this.candles();
      if (this.ready()) {
        untracked(() => this.draw(candles));
      }
    });
  }

  private create(): void {
    if (!canDrawCanvas(this.host().nativeElement.ownerDocument)) {
      this.failed.set(true); // e.g. test environments; the library would fail later, asynchronously
      return;
    }
    try {
      this.chart = createChart(this.host().nativeElement, {
        autoSize: true,
        timeScale: { timeVisible: true, secondsVisible: false },
        rightPriceScale: { scaleMargins: { top: 0.1, bottom: 0.25 } },
      });
      this.priceSeries = this.chart.addSeries(CandlestickSeries, { priceLineVisible: true });
      this.volumeSeries = this.chart.addSeries(HistogramSeries, { priceScaleId: 'volume', priceFormat: { type: 'volume' } });
      this.chart.priceScale('volume').applyOptions({ scaleMargins: { top: 0.8, bottom: 0 } });
      this.applyColours();
      this.ready.set(true);
    } catch {
      this.failed.set(true); // e.g. no canvas support (test environments)
    }
  }

  private applyColours(): void {
    const css = getComputedStyle(this.host().nativeElement);
    const token = (name: string) => css.getPropertyValue(name).trim() || undefined;
    const up = token('--up');
    const down = token('--down');
    this.chart?.applyOptions({
      layout: {
        background: { type: ColorType.Solid, color: token('--surface') ?? 'transparent' },
        textColor: token('--text-muted'),
        fontFamily: token('--font-numbers'),
      },
      grid: { vertLines: { color: token('--border') }, horzLines: { color: token('--border') } },
      rightPriceScale: { borderColor: token('--border') },
      timeScale: { borderColor: token('--border') },
    });
    this.priceSeries?.applyOptions({
      upColor: up,
      downColor: down,
      wickUpColor: up,
      wickDownColor: down,
      borderVisible: false,
    });
    this.upVolume = token('--flash-up') ?? 'rgba(0,160,80,0.4)';
    this.downVolume = token('--flash-down') ?? 'rgba(200,40,40,0.4)';
    this.drawn = { first: -1, length: 0 }; // volume colours changed: redraw all
    this.draw(this.candles());
  }

  private upVolume = 'rgba(0,160,80,0.4)';
  private downVolume = 'rgba(200,40,40,0.4)';

  private draw(candles: readonly Candle[]): void {
    if (!this.priceSeries || !this.volumeSeries) {
      return;
    }
    const first = candles[0]?.time ?? -1;
    const onlyTheEndChanged =
      first === this.drawn.first && (candles.length === this.drawn.length || candles.length === this.drawn.length + 1);
    if (onlyTheEndChanged && candles.length > 0) {
      const last = candles[candles.length - 1];
      this.priceSeries.update(this.toBar(last));
      this.volumeSeries.update(this.toVolume(last));
    } else {
      this.priceSeries.setData(candles.map((c) => this.toBar(c)));
      this.volumeSeries.setData(candles.map((c) => this.toVolume(c)));
      // A fresh data set fills the width; live updates afterwards keep the user's zoom and scroll
      this.chart?.timeScale().fitContent();
    }
    this.drawn = { first, length: candles.length };
  }

  private toBar(c: Candle) {
    return {
      time: c.time as UTCTimestamp,
      open: c.openCents / 100,
      high: c.highCents / 100,
      low: c.lowCents / 100,
      close: c.closeCents / 100,
    };
  }

  private toVolume(c: Candle) {
    return {
      time: c.time as UTCTimestamp,
      value: c.volume,
      color: c.closeCents >= c.openCents ? this.upVolume : this.downVolume,
    };
  }
}

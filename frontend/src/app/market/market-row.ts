import { Component, computed, inject, input, linkedSignal, untracked } from '@angular/core';
import { RouterLink } from '@angular/router';
import { changeFraction, direction, formatChange, formatCount, formatPrice } from './format';
import { Instrument } from './market.models';
import { TradingStore } from '../trading/trading.store';
import { MarketStore } from './market.store';

/**
 * One market watch row. Reads only its own instrument's price signal, so a price change redraws
 * just this row (#12).
 *
 * The last-price cell flashes green or red on each live change (#20). The flash restarts by
 * switching between two identical animations (odd/even change count), so no timers are needed.
 * A row that appears while scrolling doesn't flash for changes made before it appeared.
 */
@Component({
  selector: 'app-market-row',
  imports: [RouterLink],
  templateUrl: './market-row.html',
  host: {
    role: 'row',
    class: 'market-row',
    '[attr.aria-rowindex]': 'rowIndex()',
    '[class.selected]': 'selected()',
  },
})
export class MarketRow {
  private readonly store = inject(MarketStore);
  private readonly trading = inject(TradingStore);

  protected readonly selected = computed(() => this.trading.selected() === this.instrument().symbol);

  /** Picks this instrument for the order ticket. */
  protected select(): void {
    this.trading.select(this.instrument().symbol);
  }

  readonly instrument = input.required<Instrument>();
  /** 1-based position for screen readers; the header row is 1. */
  readonly rowIndex = input.required<number>();

  protected readonly state = computed(() => this.store.rowFor(this.instrument().symbol)());

  /** Change count when this row started showing this instrument; earlier changes don't flash. */
  private readonly shownFromVersion = linkedSignal(() => {
    this.instrument();
    return untracked(() => this.state()?.version ?? 0);
  });

  protected readonly bid = computed(() => formatPrice(this.state()?.bestBidCents ?? 0));
  protected readonly ask = computed(() => formatPrice(this.state()?.bestAskCents ?? 0));
  protected readonly last = computed(() => formatPrice(this.state()?.lastPriceCents ?? 0));
  protected readonly volume = computed(() => {
    const state = this.state();
    return state ? formatCount(state.volume) : '\u2013';
  });

  private readonly change = computed(() =>
    changeFraction(this.state()?.lastPriceCents ?? 0, this.instrument().startPriceCents),
  );
  protected readonly changeText = computed(() => formatChange(this.change()));
  protected readonly changeDirection = computed(() => direction(this.change()));

  protected readonly flash = computed(() => {
    // Read the starting version first, so it is fixed when the row appears, not at the first change
    const shownFrom = this.shownFromVersion();
    const state = this.state();
    if (!state?.tick || state.version <= shownFrom) {
      return '';
    }
    return `flash-${state.tick}-${state.version % 2 === 0 ? 'a' : 'b'}`;
  });
}

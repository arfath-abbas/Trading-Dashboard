import { Component, computed, input } from '@angular/core';
import { formatCount, formatPrice } from '../market/format';
import { BookDepth, BookLevel } from '../market/market.models';

interface LevelRow {
  price: string;
  quantity: string;
  orders: number;
  /** Bar length as a share of the largest quantity shown, 0–100. */
  fill: number;
}

/**
 * The top of the order book (#40): the 5 best sell prices above the spread (lowest nearest the
 * middle) and the 5 best buy prices below it, with bars showing how many shares wait at each.
 */
@Component({
  selector: 'app-order-book',
  templateUrl: './order-book.html',
  styleUrl: './order-book.scss',
})
export class OrderBook {
  readonly depth = input<BookDepth | null>(null);

  private readonly largest = computed(() => {
    const depth = this.depth();
    const all = [...(depth?.bids ?? []), ...(depth?.asks ?? [])];
    return Math.max(1, ...all.map((l) => l.quantity));
  });

  /** Highest sell first, so the best (lowest) one sits just above the spread. */
  protected readonly asks = computed(() => [...(this.depth()?.asks ?? [])].reverse().map((l) => this.row(l)));
  protected readonly bids = computed(() => (this.depth()?.bids ?? []).map((l) => this.row(l)));

  protected readonly spread = computed(() => {
    const depth = this.depth();
    const bid = depth?.bids[0]?.priceCents;
    const ask = depth?.asks[0]?.priceCents;
    return bid && ask ? formatPrice(ask - bid) : '\u2013';
  });

  private row(level: BookLevel): LevelRow {
    return {
      price: formatPrice(level.priceCents),
      quantity: formatCount(level.quantity),
      orders: level.orders,
      fill: Math.round((level.quantity / this.largest()) * 100),
    };
  }
}

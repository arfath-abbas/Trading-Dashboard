import { Component, computed, effect, inject, signal, untracked } from '@angular/core';
import { formatCount, formatMoney } from '../market/format';
import { MarketStore } from '../market/market.store';
import { OrderSide, OrderType } from './trading.models';
import { TradingStore } from './trading.store';

const MAX_QUANTITY = 1_000_000;
const MAX_PRICE_CENTS = 100_000_000;

/** "12.5" → 1250 cents; null if not a positive amount with at most 2 decimals. */
export function parseDollars(text: string): number | null {
  const trimmed = text.trim().replace(/,/g, '');
  if (!/^\d+(\.\d{1,2})?$/.test(trimmed)) {
    return null;
  }
  const cents = Math.round(Number(trimmed) * 100);
  return cents > 0 ? cents : null;
}

/**
 * The order ticket: pick buy or sell, limit or market, price and quantity for the selected
 * instrument (choose one by clicking its symbol in the table or holdings).
 *
 * The browser checks the obvious things (a price, a whole quantity, enough cash or shares) before
 * sending; the server checks them again (#38). While an order is being sent the ticket is covered
 * and locked, so it can't be submitted twice.
 */
@Component({
  selector: 'app-order-ticket',
  templateUrl: './order-ticket.html',
  styleUrl: './order-ticket.scss',
})
export class OrderTicket {
  protected readonly trading = inject(TradingStore);
  private readonly market = inject(MarketStore);

  protected readonly side = signal<OrderSide>('BUY');
  protected readonly type = signal<OrderType>('LIMIT');
  protected readonly priceText = signal('');
  protected readonly quantityText = signal('10');

  protected readonly symbol = this.trading.selected;
  private readonly row = computed(() => {
    const symbol = this.symbol();
    return symbol ? this.market.rowFor(symbol)() : null;
  });
  protected readonly instrumentName = computed(
    () => this.market.instruments().find((i) => i.symbol === this.symbol())?.name ?? '',
  );

  private readonly priceCents = computed(() => parseDollars(this.priceText()));
  private readonly quantity = computed(() => {
    const text = this.quantityText().trim();
    return /^\d+$/.test(text) ? Number(text) : null;
  });

  /** Price used for the estimate: the limit, or the best offer on the other side for a market order. */
  private readonly estimatePriceCents = computed(() => {
    if (this.type() === 'LIMIT') {
      return this.priceCents();
    }
    const row = this.row();
    const offer = this.side() === 'BUY' ? row?.bestAskCents : row?.bestBidCents;
    return offer || row?.lastPriceCents || null;
  });

  private readonly sharesHeld = computed(() => {
    const position = this.trading.account()?.positions.find((p) => p.symbol === this.symbol());
    return position ? position.quantity - position.reservedQuantity : 0;
  });

  protected readonly estimate = computed(() => {
    const price = this.estimatePriceCents();
    const quantity = this.quantity();
    return price && quantity ? formatMoney(price * quantity) : '\u2013';
  });

  protected readonly availability = computed(() =>
    this.side() === 'BUY'
      ? `${formatMoney(this.trading.availableCashCents())} available`
      : `${formatCount(this.sharesHeld())} shares available`,
  );

  /** First problem with the form, shown under it; null when it can be sent. */
  protected readonly problem = computed<string | null>(() => {
    if (!this.symbol()) {
      return 'Choose an instrument: click a symbol in the table.';
    }
    const quantity = this.quantity();
    if (quantity === null || quantity < 1 || quantity > MAX_QUANTITY) {
      return `Enter a whole number of shares from 1 to ${formatCount(MAX_QUANTITY)}.`;
    }
    if (this.type() === 'LIMIT') {
      const price = this.priceCents();
      if (price === null || price > MAX_PRICE_CENTS) {
        return 'Enter a price, e.g. 102.50.';
      }
    }
    if (this.side() === 'SELL' && quantity > this.sharesHeld()) {
      return `You have ${formatCount(this.sharesHeld())} ${this.symbol()} shares available to sell.`;
    }
    const price = this.estimatePriceCents();
    if (this.side() === 'BUY' && price && price * quantity > this.trading.availableCashCents()) {
      return 'Not enough available cash for this order.';
    }
    return null;
  });

  protected readonly submitLabel = computed(() =>
    `Place ${this.side() === 'BUY' ? 'buy' : 'sell'} order${this.symbol() ? ' for ' + this.symbol() : ''}`,
  );

  constructor() {
    // When another instrument is picked, start from its current price on the side being traded
    effect(() => {
      this.symbol();
      untracked(() => this.fillPrice());
    });
  }

  protected setSide(side: OrderSide): void {
    this.side.set(side);
    this.fillPrice();
  }

  protected setType(type: OrderType): void {
    this.type.set(type);
  }

  protected onPrice(event: Event): void {
    this.priceText.set((event.target as HTMLInputElement).value);
    this.trading.clearTicketError();
  }

  protected onQuantity(event: Event): void {
    this.quantityText.set((event.target as HTMLInputElement).value);
    this.trading.clearTicketError();
  }

  protected submit(event: Event): void {
    event.preventDefault();
    const symbol = this.symbol();
    if (this.problem() !== null || !symbol || this.trading.submitting()) {
      return;
    }
    this.trading.placeOrder({
      symbol,
      side: this.side(),
      type: this.type(),
      priceCents: this.type() === 'LIMIT' ? this.priceCents() : null,
      quantity: this.quantity()!,
    });
  }

  private fillPrice(): void {
    const row = this.row();
    const cents = (this.side() === 'BUY' ? row?.bestAskCents : row?.bestBidCents) || row?.lastPriceCents || 0;
    this.priceText.set(cents > 0 ? (cents / 100).toFixed(2) : '');
  }
}

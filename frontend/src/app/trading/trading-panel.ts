import { Component, computed, inject } from '@angular/core';
import { formatCount, formatMoney, formatPrice, formatProfit } from '../market/format';
import { MarketStore } from '../market/market.store';
import { OrderList } from './order-list';
import { OrderTicket } from './order-ticket';
import { TradingStore } from './trading.store';

interface HoldingRow {
  symbol: string;
  quantity: string;
  averageCost: string;
  last: string;
  profit: string;
  direction: 'up' | 'down' | 'flat';
}

/**
 * The right-hand panel: start a demo session, then balances, holdings with live profit/loss,
 * the order ticket and the guest's orders (#18).
 */
@Component({
  selector: 'app-trading-panel',
  imports: [OrderTicket, OrderList],
  templateUrl: './trading-panel.html',
  styleUrl: './trading-panel.scss',
})
export class TradingPanel {
  protected readonly trading = inject(TradingStore);
  private readonly market = inject(MarketStore);

  protected readonly cash = computed(() => formatMoney(this.trading.account()?.cashCents ?? 0));
  protected readonly available = computed(() => formatMoney(this.trading.availableCashCents()));
  protected readonly reserved = computed(() => formatMoney(this.trading.account()?.reservedCashCents ?? 0));

  /** Value and profit of each holding at the latest price (falls back to cost until a price arrives). */
  private readonly valued = computed(() =>
    (this.trading.account()?.positions ?? []).map((p) => {
      const last = this.market.rowFor(p.symbol)()?.lastPriceCents ?? 0;
      const value = last > 0 ? last * p.quantity : p.costCents;
      return { position: p, last, value, profit: value - p.costCents };
    }),
  );

  protected readonly holdings = computed<HoldingRow[]>(() =>
    this.valued().map(({ position, last, profit }) => ({
      symbol: position.symbol,
      quantity: formatCount(position.quantity),
      averageCost: formatPrice(position.quantity > 0 ? Math.round(position.costCents / position.quantity) : 0),
      last: formatPrice(last),
      profit: formatProfit(profit),
      direction: profit > 0 ? 'up' : profit < 0 ? 'down' : 'flat',
    })),
  );

  private readonly totalProfitCents = computed(() => this.valued().reduce((sum, h) => sum + h.profit, 0));
  protected readonly totalProfit = computed(() => formatProfit(this.totalProfitCents()));
  protected readonly totalDirection = computed(() =>
    this.totalProfitCents() > 0 ? 'up' : this.totalProfitCents() < 0 ? 'down' : 'flat',
  );
  protected readonly holdingsValue = computed(() => formatMoney(this.valued().reduce((sum, h) => sum + h.value, 0)));
}

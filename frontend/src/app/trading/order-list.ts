import { DatePipe } from '@angular/common';
import { Component, computed, inject } from '@angular/core';
import { formatCount, formatPrice } from '../market/format';
import { isOpen, OrderStatus } from './trading.models';
import { TradingStore } from './trading.store';

const STATUS_LABELS: Record<OrderStatus, string> = {
  PENDING: 'Sending',
  OPEN: 'Open',
  FILLED: 'Filled',
  CANCELLED: 'Cancelled',
  REJECTED: 'Rejected',
};

/** The guest's orders, newest first, with a Cancel button on open ones. Updates live. */
@Component({
  selector: 'app-order-list',
  imports: [DatePipe],
  templateUrl: './order-list.html',
})
export class OrderList {
  protected readonly trading = inject(TradingStore);

  protected readonly rows = computed(() =>
    this.trading.orders().map((order) => ({
      order,
      open: isOpen(order),
      status: STATUS_LABELS[order.status],
      price: order.type === 'MARKET' ? 'Market' : formatPrice(order.priceCents),
      filled: `${formatCount(order.filledQuantity)} / ${formatCount(order.quantity)}`,
      average: order.filledQuantity > 0 ? formatPrice(order.averageFillPriceCents) : '\u2013',
      cancelling: this.trading.cancelling().includes(order.orderRef),
    })),
  );
}

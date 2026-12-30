package io.github.arfathabbas.trading.engine;

/**
 * An order waiting in the book. Also a node in its price level's queue (oldest first), so it can
 * be removed in constant time when cancelled or filled.
 */
final class RestingOrder {

    final long orderId;
    final Side side;
    final long priceCents;
    long remaining;

    PriceLevel level;
    RestingOrder previous;
    RestingOrder next;

    RestingOrder(long orderId, Side side, long priceCents, long remaining) {
        this.orderId = orderId;
        this.side = side;
        this.priceCents = priceCents;
        this.remaining = remaining;
    }
}

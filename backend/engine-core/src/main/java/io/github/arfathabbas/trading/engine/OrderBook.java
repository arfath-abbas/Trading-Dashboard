package io.github.arfathabbas.trading.engine;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.TreeMap;

/**
 * The waiting buy and sell orders for one instrument, matched by price-time priority.
 *
 * <p>A new order first trades against the best-priced waiting orders on the other side (highest
 * buy, lowest sell), oldest first at each price. Each trade happens at the waiting order's price.
 * Whatever is left of the new order then waits in the book.
 *
 * <p>Not thread-safe: each book must be used by one thread at a time.
 */
public final class OrderBook {

    private final String symbol;
    /** Buy orders by price, highest first; each price holds orders oldest first. */
    private final NavigableMap<Long, ArrayDeque<RestingOrder>> bids = new TreeMap<>(Comparator.reverseOrder());
    /** Sell orders by price, lowest first. */
    private final NavigableMap<Long, ArrayDeque<RestingOrder>> asks = new TreeMap<>();
    private long nextTradeId = 1;

    public OrderBook(String symbol) {
        this.symbol = symbol;
    }

    public String symbol() {
        return symbol;
    }

    /**
     * Adds a limit order: buy or sell up to {@code quantity} shares, at {@code priceCents} or better.
     *
     * @return the trades it made, in the order they happened (empty if nothing matched)
     */
    public List<Trade> submitLimit(long orderId, Side side, long priceCents, long quantity) {
        if (priceCents <= 0) {
            throw new IllegalArgumentException("priceCents must be positive: " + priceCents);
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive: " + quantity);
        }

        NavigableMap<Long, ArrayDeque<RestingOrder>> opposite = side == Side.BUY ? asks : bids;
        List<Trade> trades = new ArrayList<>();
        long remaining = quantity;

        while (remaining > 0 && !opposite.isEmpty()) {
            Map.Entry<Long, ArrayDeque<RestingOrder>> best = opposite.firstEntry();
            long bestPrice = best.getKey();
            boolean crosses = side == Side.BUY ? bestPrice <= priceCents : bestPrice >= priceCents;
            if (!crosses) {
                break;
            }

            ArrayDeque<RestingOrder> queue = best.getValue();
            while (remaining > 0 && !queue.isEmpty()) {
                RestingOrder resting = queue.peekFirst();
                long traded = Math.min(remaining, resting.remaining);
                long buyId = side == Side.BUY ? orderId : resting.orderId;
                long sellId = side == Side.SELL ? orderId : resting.orderId;
                trades.add(new Trade(nextTradeId++, buyId, sellId, bestPrice, traded));
                remaining -= traded;
                resting.remaining -= traded;
                if (resting.remaining == 0) {
                    queue.pollFirst();
                }
            }
            if (queue.isEmpty()) {
                opposite.pollFirstEntry();
            }
        }

        if (remaining > 0) {
            NavigableMap<Long, ArrayDeque<RestingOrder>> own = side == Side.BUY ? bids : asks;
            own.computeIfAbsent(priceCents, p -> new ArrayDeque<>()).addLast(new RestingOrder(orderId, remaining));
        }
        return trades.isEmpty() ? Collections.emptyList() : trades;
    }

    /** Highest waiting buy price, or 0 if there are no buy orders. */
    public long bestBidCents() {
        return bids.isEmpty() ? 0 : bids.firstKey();
    }

    /** Lowest waiting sell price, or 0 if there are no sell orders. */
    public long bestAskCents() {
        return asks.isEmpty() ? 0 : asks.firstKey();
    }

    /** Total shares waiting to be bought or sold at one price. */
    public long quantityAt(Side side, long priceCents) {
        ArrayDeque<RestingOrder> queue = (side == Side.BUY ? bids : asks).get(priceCents);
        if (queue == null) {
            return 0;
        }
        long total = 0;
        for (RestingOrder order : queue) {
            total += order.remaining;
        }
        return total;
    }

    /** Number of distinct prices with waiting orders on one side. */
    public int depth(Side side) {
        return (side == Side.BUY ? bids : asks).size();
    }

    private static final class RestingOrder {
        private final long orderId;
        private long remaining;

        private RestingOrder(long orderId, long remaining) {
            this.orderId = orderId;
            this.remaining = remaining;
        }
    }
}

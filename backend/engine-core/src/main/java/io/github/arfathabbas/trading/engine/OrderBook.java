package io.github.arfathabbas.trading.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.NavigableMap;
import java.util.Objects;
import java.util.TreeMap;

/**
 * The waiting buy and sell orders for one instrument, matched by price-time priority.
 *
 * <p>A new order first trades against the best-priced waiting orders on the other side (highest
 * buy, lowest sell), oldest first at each price. Each trade happens at the waiting order's price.
 * <ul>
 *   <li>A <b>limit</b> order only trades at its price or better; whatever is left waits in the book.</li>
 *   <li>A <b>market</b> order trades at any price, walking through as many price levels as it
 *       needs; whatever cannot be filled is cancelled. Market orders never wait in the book.</li>
 *   <li><b>Cancel</b> removes a waiting order (or what is left of it).</li>
 * </ul>
 *
 * <p>Trades go to the {@link TradeListener} as they happen. Data structures: a sorted map of price
 * levels per side (O(log n) to find or add a price), each level a linked queue of orders, plus a
 * map from order id to order so cancel is O(1) after the lookup.
 *
 * <p>Not thread-safe: each book must be used by one thread at a time.
 */
public final class OrderBook {

    private final String symbol;
    private final TradeListener listener;
    /** Buy levels by price, highest first. */
    private final NavigableMap<Long, PriceLevel> bids = new TreeMap<>(Comparator.reverseOrder());
    /** Sell levels by price, lowest first. */
    private final NavigableMap<Long, PriceLevel> asks = new TreeMap<>();
    private final Map<Long, RestingOrder> orders = new HashMap<>();
    private long nextTradeId = 1;

    public OrderBook(String symbol, TradeListener listener) {
        this.symbol = Objects.requireNonNull(symbol, "symbol");
        this.listener = Objects.requireNonNull(listener, "listener");
    }

    public String symbol() {
        return symbol;
    }

    /**
     * Buys or sells up to {@code quantity} shares at {@code priceCents} or better.
     *
     * @return the quantity left waiting in the book (0 if it was filled completely)
     * @throws IllegalArgumentException if price or quantity is not positive, or the id is already waiting
     */
    public long submitLimit(long orderId, Side side, long priceCents, long quantity) {
        requirePositive(priceCents, "priceCents");
        requirePositive(quantity, "quantity");
        requireNewId(orderId);

        long remaining = match(orderId, side, priceCents, quantity);
        if (remaining > 0) {
            RestingOrder order = new RestingOrder(orderId, side, priceCents, remaining);
            sideOf(side).computeIfAbsent(priceCents, PriceLevel::new).append(order);
            orders.put(orderId, order);
        }
        return remaining;
    }

    /**
     * Buys or sells up to {@code quantity} shares at whatever prices are waiting.
     *
     * @return the quantity that could not be filled and was cancelled (0 if filled completely)
     * @throws IllegalArgumentException if quantity is not positive, or the id is already waiting
     */
    public long submitMarket(long orderId, Side side, long quantity) {
        requirePositive(quantity, "quantity");
        requireNewId(orderId);
        long anyPrice = side == Side.BUY ? Long.MAX_VALUE : Long.MIN_VALUE;
        return match(orderId, side, anyPrice, quantity);
    }

    /**
     * Removes a waiting order.
     *
     * @return true if it was waiting and is now cancelled; false if it was unknown or already filled
     */
    public boolean cancel(long orderId) {
        RestingOrder order = orders.remove(orderId);
        if (order == null) {
            return false;
        }
        PriceLevel level = order.level;
        level.remove(order);
        if (level.isEmpty()) {
            sideOf(order.side).remove(level.priceCents);
        }
        return true;
    }

    /** Trades the incoming order against the other side while prices cross. Returns what is left. */
    private long match(long orderId, Side side, long limitPriceCents, long quantity) {
        NavigableMap<Long, PriceLevel> opposite = side == Side.BUY ? asks : bids;
        long remaining = quantity;

        while (remaining > 0 && !opposite.isEmpty()) {
            PriceLevel level = opposite.firstEntry().getValue();
            boolean crosses = side == Side.BUY
                    ? level.priceCents <= limitPriceCents
                    : level.priceCents >= limitPriceCents;
            if (!crosses) {
                break;
            }

            while (remaining > 0 && !level.isEmpty()) {
                RestingOrder resting = level.head;
                long traded = Math.min(remaining, resting.remaining);
                remaining -= traded;
                resting.remaining -= traded;
                level.reduce(traded);
                if (resting.remaining == 0) {
                    level.remove(resting);
                    orders.remove(resting.orderId);
                }
                long buyId = side == Side.BUY ? orderId : resting.orderId;
                long sellId = side == Side.SELL ? orderId : resting.orderId;
                listener.onTrade(new Trade(nextTradeId++, buyId, sellId, level.priceCents, traded));
            }
            if (level.isEmpty()) {
                opposite.pollFirstEntry();
            }
        }
        return remaining;
    }

    /** Highest waiting buy price, or 0 if there are no buy orders. */
    public long bestBidCents() {
        return bids.isEmpty() ? 0 : bids.firstKey();
    }

    /** Lowest waiting sell price, or 0 if there are no sell orders. */
    public long bestAskCents() {
        return asks.isEmpty() ? 0 : asks.firstKey();
    }

    /** Total shares waiting at one price on one side. */
    public long quantityAt(Side side, long priceCents) {
        PriceLevel level = sideOf(side).get(priceCents);
        return level == null ? 0 : level.totalQuantity;
    }

    /** Shares of an order still waiting, or 0 if it is not in the book. */
    public long remainingQuantity(long orderId) {
        RestingOrder order = orders.get(orderId);
        return order == null ? 0 : order.remaining;
    }

    /** The best {@code max} prices on one side (highest buys / lowest sells first). */
    public List<DepthLevel> topLevels(Side side, int max) {
        List<DepthLevel> levels = new ArrayList<>(Math.min(max, depth(side)));
        for (PriceLevel level : sideOf(side).values()) {
            if (levels.size() == max) {
                break;
            }
            levels.add(new DepthLevel(level.priceCents, level.totalQuantity, level.orderCount));
        }
        return levels;
    }

    /** Number of distinct prices with waiting orders on one side. */
    public int depth(Side side) {
        return sideOf(side).size();
    }

    /** Number of orders waiting on both sides. */
    public int orderCount() {
        return orders.size();
    }

    private NavigableMap<Long, PriceLevel> sideOf(Side side) {
        return side == Side.BUY ? bids : asks;
    }

    private void requireNewId(long orderId) {
        if (orders.containsKey(orderId)) {
            throw new IllegalArgumentException("order " + orderId + " is already in the book");
        }
    }

    private static void requirePositive(long value, String name) {
        if (value <= 0) {
            throw new IllegalArgumentException(name + " must be positive: " + value);
        }
    }
}

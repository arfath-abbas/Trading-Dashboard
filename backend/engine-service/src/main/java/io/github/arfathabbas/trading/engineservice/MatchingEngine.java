package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import io.github.arfathabbas.trading.contracts.TradeEvent;
import io.github.arfathabbas.trading.engine.OrderBook;
import io.github.arfathabbas.trading.engine.Side;
import io.github.arfathabbas.trading.engine.Trade;
import java.time.Clock;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Holds the order books for a group of instruments, gives orders their ids, publishes every trade
 * and keeps the latest prices for the conflated price feed.
 *
 * <p>Not thread-safe on purpose: each instance belongs to exactly one {@link EngineShard} thread
 * (single writer), so no locks are needed. Order ids start at {@code firstOrderId} and go up by
 * {@code orderIdStep}, so shards can hand out ids that never clash.
 */
public class MatchingEngine {

    private final Map<String, OrderBook> books = new HashMap<>();
    /** Trades made during the current call; every book reports into it. */
    private final List<Trade> pendingTrades = new ArrayList<>();
    private final PriceTracker prices;
    private final TradePublisher publisher;
    private final Clock clock;
    private final long runId;
    private final long orderIdStep;
    private long nextOrderId;
    private TradeObserver observer = TradeObserver.NONE;

    public MatchingEngine(List<Instrument> instruments, TradePublisher publisher, Clock clock) {
        this(instruments, publisher, clock, 1, 1, clock.millis());
    }

    public MatchingEngine(List<Instrument> instruments, TradePublisher publisher, Clock clock,
            long firstOrderId, long orderIdStep, long runId) {
        this.publisher = publisher;
        this.clock = clock;
        this.nextOrderId = firstOrderId;
        this.orderIdStep = orderIdStep;
        this.runId = runId;
        this.prices = new PriceTracker(instruments);
        for (Instrument instrument : instruments) {
            books.put(instrument.symbol(), new OrderBook(instrument.symbol(), pendingTrades::add));
        }
    }

    /** Also tells {@code observer} about every trade, with both order ids (used for users' fills). */
    void observeTrades(TradeObserver observer) {
        this.observer = observer;
    }

    /** Adds a limit order; whatever doesn't trade waits in the book. */
    public OrderResult submitLimit(String symbol, Side side, long priceCents, long quantity) {
        return submitLimit(newOrderId(), symbol, side, priceCents, quantity);
    }

    /** Adds a limit order with an id from {@link #newOrderId()}. */
    public OrderResult submitLimit(long orderId, String symbol, Side side, long priceCents, long quantity) {
        OrderBook book = book(symbol);
        long resting = book.submitLimit(orderId, side, priceCents, quantity);
        return new OrderResult(orderId, afterChange(book), resting);
    }

    /** Trades at whatever prices are waiting; whatever can't be filled is cancelled. */
    public OrderResult submitMarket(String symbol, Side side, long quantity) {
        OrderBook book = book(symbol);
        long orderId = newOrderId();
        long unfilled = book.submitMarket(orderId, side, quantity);
        return new OrderResult(orderId, afterChange(book), unfilled);
    }

    /** Cancels a waiting order. Returns false if it is unknown or already filled. */
    public boolean cancel(String symbol, long orderId) {
        OrderBook book = book(symbol);
        boolean cancelled = book.cancel(orderId);
        if (cancelled) {
            prices.onBestPrices(symbol, book.bestBidCents(), book.bestAskCents());
        }
        return cancelled;
    }

    /** A fresh order id, for callers that must know the id before the order trades. */
    public long newOrderId() {
        long id = nextOrderId;
        nextOrderId += orderIdStep;
        return id;
    }

    public boolean trades(String symbol) {
        return books.containsKey(symbol);
    }

    /** Latest prices that changed since the last call (or all, if {@code all}); see {@link PriceTracker}. */
    public List<InstrumentPrice> drainPrices(boolean all) {
        return prices.drain(all, clock.instant());
    }

    /** Price of the latest trade, or the instrument's start price before its first trade. */
    public long lastPriceCents(String symbol) {
        book(symbol);
        return prices.lastPriceCents(symbol);
    }

    /** Number of orders waiting in one instrument's book. */
    public int restingOrderCount(String symbol) {
        return book(symbol).orderCount();
    }

    public long runId() {
        return runId;
    }

    Instant now() {
        return clock.instant();
    }

    private OrderBook book(String symbol) {
        OrderBook book = books.get(symbol);
        if (book == null) {
            throw new IllegalArgumentException("unknown symbol: " + symbol);
        }
        return book;
    }

    /** Records the book's new best prices, then publishes any trades the last order made. */
    private List<TradeEvent> afterChange(OrderBook book) {
        String symbol = book.symbol();
        prices.onBestPrices(symbol, book.bestBidCents(), book.bestAskCents());
        if (pendingTrades.isEmpty()) {
            return List.of();
        }
        Instant now = clock.instant();
        List<TradeEvent> events = new ArrayList<>(pendingTrades.size());
        for (Trade trade : pendingTrades) {
            events.add(new TradeEvent(symbol, runId, trade.tradeId(), trade.priceCents(), trade.quantity(), now));
            prices.onTrade(symbol, trade.priceCents(), trade.quantity());
            observer.onTrade(symbol, trade, now);
        }
        pendingTrades.clear();
        events.forEach(publisher::publish);
        return events;
    }
}

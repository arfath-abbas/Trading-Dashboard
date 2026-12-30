package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instrument;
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
 * Holds the order books for a group of instruments, gives orders their ids and publishes every
 * trade.
 *
 * <p>Not thread-safe on purpose: each instance belongs to exactly one {@link EngineShard} thread
 * (single writer), so no locks are needed. Order ids start at {@code firstOrderId} and go up by
 * {@code orderIdStep}, so shards can hand out ids that never clash.
 */
public class MatchingEngine {

    private final Map<String, OrderBook> books = new HashMap<>();
    private final Map<String, Long> lastPriceCents = new HashMap<>();
    /** Trades made during the current call; every book reports into it. */
    private final List<Trade> pendingTrades = new ArrayList<>();
    private final TradePublisher publisher;
    private final Clock clock;
    private final long orderIdStep;
    private long nextOrderId;

    public MatchingEngine(List<Instrument> instruments, TradePublisher publisher, Clock clock) {
        this(instruments, publisher, clock, 1, 1);
    }

    public MatchingEngine(List<Instrument> instruments, TradePublisher publisher, Clock clock,
            long firstOrderId, long orderIdStep) {
        this.publisher = publisher;
        this.clock = clock;
        this.nextOrderId = firstOrderId;
        this.orderIdStep = orderIdStep;
        for (Instrument instrument : instruments) {
            books.put(instrument.symbol(), new OrderBook(instrument.symbol(), pendingTrades::add));
            lastPriceCents.put(instrument.symbol(), instrument.startPriceCents());
        }
    }

    /** Adds a limit order; whatever doesn't trade waits in the book. */
    public OrderResult submitLimit(String symbol, Side side, long priceCents, long quantity) {
        OrderBook book = book(symbol);
        long orderId = nextId();
        long resting = book.submitLimit(orderId, side, priceCents, quantity);
        return new OrderResult(orderId, publishPending(symbol), resting);
    }

    /** Trades at whatever prices are waiting; whatever can't be filled is cancelled. */
    public OrderResult submitMarket(String symbol, Side side, long quantity) {
        OrderBook book = book(symbol);
        long orderId = nextId();
        long unfilled = book.submitMarket(orderId, side, quantity);
        return new OrderResult(orderId, publishPending(symbol), unfilled);
    }

    /** Cancels a waiting order. Returns false if it is unknown or already filled. */
    public boolean cancel(String symbol, long orderId) {
        return book(symbol).cancel(orderId);
    }

    /** Price of the latest trade, or the instrument's start price before its first trade. */
    public long lastPriceCents(String symbol) {
        book(symbol);
        return lastPriceCents.get(symbol);
    }

    /** Number of orders waiting in one instrument's book. */
    public int restingOrderCount(String symbol) {
        return book(symbol).orderCount();
    }

    private long nextId() {
        long id = nextOrderId;
        nextOrderId += orderIdStep;
        return id;
    }

    private OrderBook book(String symbol) {
        OrderBook book = books.get(symbol);
        if (book == null) {
            throw new IllegalArgumentException("unknown symbol: " + symbol);
        }
        return book;
    }

    private List<TradeEvent> publishPending(String symbol) {
        if (pendingTrades.isEmpty()) {
            return List.of();
        }
        Instant now = clock.instant();
        List<TradeEvent> events = new ArrayList<>(pendingTrades.size());
        for (Trade trade : pendingTrades) {
            events.add(new TradeEvent(symbol, trade.tradeId(), trade.priceCents(), trade.quantity(), now));
        }
        pendingTrades.clear();
        lastPriceCents.put(symbol, events.getLast().priceCents());
        events.forEach(publisher::publish);
        return events;
    }
}

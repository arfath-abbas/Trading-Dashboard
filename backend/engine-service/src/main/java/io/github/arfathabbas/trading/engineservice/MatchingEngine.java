package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.TradeEvent;
import io.github.arfathabbas.trading.engine.OrderBook;
import io.github.arfathabbas.trading.engine.Side;
import io.github.arfathabbas.trading.engine.Trade;
import java.time.Clock;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Holds one order book per instrument and publishes every trade.
 *
 * <p>Order books are not thread-safe, so every call goes through one lock. That is enough while
 * a single bot thread drives the engine; milestone 2/3 revisit this for higher throughput.
 */
public class MatchingEngine {

    private final Map<String, OrderBook> books = new HashMap<>();
    private final Map<String, Long> lastPriceCents = new HashMap<>();
    private final TradePublisher publisher;
    private final Clock clock;
    private long nextOrderId = 1;

    public MatchingEngine(List<Instrument> instruments, TradePublisher publisher, Clock clock) {
        this.publisher = publisher;
        this.clock = clock;
        for (Instrument instrument : instruments) {
            books.put(instrument.symbol(), new OrderBook(instrument.symbol()));
            lastPriceCents.put(instrument.symbol(), instrument.startPriceCents());
        }
    }

    /**
     * Adds a limit order to the instrument's book and publishes any trades it makes.
     *
     * @return the trades, in the order they happened
     */
    public synchronized List<TradeEvent> submitLimit(String symbol, Side side, long priceCents, long quantity) {
        OrderBook book = books.get(symbol);
        if (book == null) {
            throw new IllegalArgumentException("unknown symbol: " + symbol);
        }
        List<Trade> trades = book.submitLimit(nextOrderId++, side, priceCents, quantity);
        if (trades.isEmpty()) {
            return List.of();
        }

        Instant now = clock.instant();
        List<TradeEvent> events = trades.stream()
                .map(t -> new TradeEvent(symbol, t.tradeId(), t.priceCents(), t.quantity(), now))
                .toList();
        lastPriceCents.put(symbol, events.getLast().priceCents());
        events.forEach(publisher::publish);
        return events;
    }

    /** Price of the latest trade, or the instrument's start price before its first trade. */
    public synchronized long lastPriceCents(String symbol) {
        Long price = lastPriceCents.get(symbol);
        if (price == null) {
            throw new IllegalArgumentException("unknown symbol: " + symbol);
        }
        return price;
    }
}

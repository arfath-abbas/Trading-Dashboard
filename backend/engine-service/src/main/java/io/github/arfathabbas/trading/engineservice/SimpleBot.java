package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.engine.Side;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.random.RandomGenerator;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Walking-skeleton bot: on every tick it places one random limit order per instrument, a little
 * above or below the last trade price. Some orders cross and trade, so the price drifts.
 *
 * <p>It remembers its waiting orders and cancels the oldest once it has more than
 * {@link #MAX_WAITING_ORDERS} per instrument, so the book stays small. Milestone 3 replaces this
 * bot with market makers and takers.
 */
public class SimpleBot {

    /** Orders are placed up to this many basis points (hundredths of a percent) from the last price. */
    static final int MAX_OFFSET_BPS = 50;
    static final long MAX_QUANTITY = 100;
    static final int MAX_WAITING_ORDERS = 50;

    private final MatchingEngine engine;
    private final List<Instrument> instruments;
    private final RandomGenerator random;
    /** Ids of this bot's orders that were left waiting, oldest first, per symbol. Only the bot thread uses it. */
    private final Map<String, Deque<Long>> waiting = new HashMap<>();

    public SimpleBot(MatchingEngine engine, List<Instrument> instruments, RandomGenerator random) {
        this.engine = engine;
        this.instruments = instruments;
        this.random = random;
    }

    @Scheduled(fixedRateString = "${engine.bot.interval}")
    public void tick() {
        for (Instrument instrument : instruments) {
            placeRandomOrder(instrument.symbol());
        }
    }

    void placeRandomOrder(String symbol) {
        long reference = engine.lastPriceCents(symbol);
        Side side = random.nextBoolean() ? Side.BUY : Side.SELL;
        int offsetBps = random.nextInt(-MAX_OFFSET_BPS, MAX_OFFSET_BPS + 1);
        long price = Math.max(1, reference + reference * offsetBps / 10_000);
        long quantity = random.nextLong(1, MAX_QUANTITY + 1);

        OrderResult result = engine.submitLimit(symbol, side, price, quantity);

        Deque<Long> mine = waiting.computeIfAbsent(symbol, s -> new ArrayDeque<>());
        if (result.leftoverQuantity() > 0) {
            mine.addLast(result.orderId());
        }
        while (mine.size() > MAX_WAITING_ORDERS) {
            // May already be filled; cancel then simply returns false
            engine.cancel(symbol, mine.pollFirst());
        }
    }
}

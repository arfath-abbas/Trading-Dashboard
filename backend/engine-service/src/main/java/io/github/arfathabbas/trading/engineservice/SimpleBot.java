package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.engine.Side;
import java.util.List;
import java.util.random.RandomGenerator;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Walking-skeleton bot: on every tick it places one random limit order per instrument, a little
 * above or below the last trade price. Some orders cross and trade, so the price drifts.
 *
 * <p>Milestone 3 replaces this with market makers and takers. Until then orders that never trade
 * stay in the book (there is no cancel yet), which is fine at the skeleton's low rate.
 */
public class SimpleBot {

    /** Orders are placed up to this many basis points (hundredths of a percent) from the last price. */
    static final int MAX_OFFSET_BPS = 50;
    static final long MAX_QUANTITY = 100;

    private final MatchingEngine engine;
    private final List<Instrument> instruments;
    private final RandomGenerator random;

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
        engine.submitLimit(symbol, side, price, quantity);
    }
}

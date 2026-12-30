package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.engine.Side;
import java.util.Arrays;
import java.util.List;
import java.util.random.RandomGenerator;

/**
 * The bots for one shard's instruments (#15, #16):
 * <ul>
 *   <li>A <b>market maker</b> per instrument keeps buy and sell offers on both sides of its idea of
 *       the fair price, at {@link #LEVELS} prices each. Every time it requotes, the fair price takes
 *       a small random step, so prices drift up and down over time.</li>
 *   <li><b>Takers</b> send small market orders that trade against the makers' offers. Every trade in
 *       the market comes from a taker hitting a maker.</li>
 * </ul>
 * Each step picks one instrument, busy ones far more often than quiet ones, and does either a
 * taker order or a maker requote. Not thread-safe: runs on its shard's thread.
 */
final class MarketBots {

    static final int LEVELS = 3;
    /** Half the gap between the maker's best buy and sell, as a fraction of the price (5 basis points). */
    static final double HALF_SPREAD = 0.0005;
    /** Typical size of the fair price's random step per requote (5 basis points). */
    static final double FAIR_STEP = 0.0005;
    static final double TAKER_SHARE = 0.5;
    static final long MIN_MAKER_SIZE = 50;
    static final long MAX_MAKER_SIZE = 300;
    static final long MAX_TAKER_SIZE = 100;

    private final MatchingEngine engine;
    private final String[] symbols;
    private final double[] fairCents;
    /** Each maker's waiting order ids: buys at even positions, sells at odd; 0 = none. */
    private final long[][] quoteIds;
    private final double[] cumulativeWeight;
    private final RandomGenerator random;

    /**
     * @param weights how often each instrument is picked, relative to the others (same order as instruments)
     */
    MarketBots(MatchingEngine engine, List<Instrument> instruments, double[] weights, RandomGenerator random) {
        if (weights.length != instruments.size()) {
            throw new IllegalArgumentException("one weight per instrument expected");
        }
        this.engine = engine;
        this.random = random;
        int n = instruments.size();
        symbols = new String[n];
        fairCents = new double[n];
        quoteIds = new long[n][2 * LEVELS];
        cumulativeWeight = new double[n];
        double total = 0;
        for (int i = 0; i < n; i++) {
            symbols[i] = instruments.get(i).symbol();
            fairCents[i] = instruments.get(i).startPriceCents();
            total += weights[i];
            cumulativeWeight[i] = total;
        }
    }

    /** Places every maker's first offers so all books have prices. Returns the orders sent. */
    int quoteAll() {
        int sent = 0;
        for (int i = 0; i < symbols.length; i++) {
            sent += requote(i, false);
        }
        return sent;
    }

    /** Does one bot action on one instrument. Returns the orders sent (limit, market and cancel each count). */
    int step() {
        if (symbols.length == 0) {
            return 0;
        }
        int i = pickInstrument();
        return random.nextDouble() < TAKER_SHARE ? take(i) : requote(i, true);
    }

    private int take(int i) {
        Side side = random.nextBoolean() ? Side.BUY : Side.SELL;
        engine.submitMarket(symbols[i], side, 1 + random.nextLong(MAX_TAKER_SIZE));
        return 1;
    }

    private int requote(int i, boolean moveFairPrice) {
        int sent = 0;
        long[] ids = quoteIds[i];
        for (int k = 0; k < ids.length; k++) {
            if (ids[k] != 0) {
                engine.cancel(symbols[i], ids[k]);
                ids[k] = 0;
                sent++;
            }
        }

        if (moveFairPrice) {
            fairCents[i] = Math.max(1, fairCents[i] * Math.exp(random.nextGaussian() * FAIR_STEP));
        }
        double fair = fairCents[i];
        double half = Math.max(1, fair * HALF_SPREAD);
        for (int level = 0; level < LEVELS; level++) {
            double distance = half * (2 * level + 1);
            long bid = (long) Math.floor(fair - distance);
            long ask = (long) Math.ceil(fair + distance);
            if (bid >= 1) {
                ids[2 * level] = engine.submitLimit(symbols[i], Side.BUY, bid, makerSize()).orderId();
                sent++;
            }
            ids[2 * level + 1] = engine.submitLimit(symbols[i], Side.SELL, ask, makerSize()).orderId();
            sent++;
        }
        return sent;
    }

    private long makerSize() {
        return random.nextLong(MIN_MAKER_SIZE, MAX_MAKER_SIZE + 1);
    }

    private int pickInstrument() {
        double target = random.nextDouble() * cumulativeWeight[cumulativeWeight.length - 1];
        int found = Arrays.binarySearch(cumulativeWeight, target);
        int index = found >= 0 ? found + 1 : -found - 1;
        return Math.min(index, symbols.length - 1);
    }
}

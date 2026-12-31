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
 *       a small random step.</li>
 *   <li><b>Takers</b> send small market orders that trade against the makers' offers. Each taker
 *       order nudges the maker's fair price its way (price impact): buying pushes it up.</li>
 *   <li><b>Trend followers</b> are takers that trade with the recent move instead of at random,
 *       so moves tend to run for a while before reversing.</li>
 *   <li><b>Sector news</b> ({@link #applyNews}) moves the fair price of every instrument in a
 *       sector at once; their makers requote straight away.</li>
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
    /** How quickly the remembered trend follows new moves (weight of the latest move). */
    static final double TREND_WEIGHT = 0.2;

    private final MatchingEngine engine;
    private final String[] symbols;
    private final String[] sectors;
    private final double[] fairCents;
    /** Recent direction of the fair price per instrument: a moving average of its log steps. */
    private final double[] trend;
    /** Each maker's waiting order ids: buys at even positions, sells at odd; 0 = none. */
    private final long[][] quoteIds;
    private final double[] cumulativeWeight;
    private final RandomGenerator random;
    private final double trendShare;
    private final double impact;

    /**
     * @param weights         how often each instrument is picked, relative to the others (same order as instruments)
     * @param trendShare      share of taker orders sent by trend followers
     * @param priceImpactBps  fair-price move per taker order, in basis points
     */
    MarketBots(MatchingEngine engine, List<Instrument> instruments, double[] weights, RandomGenerator random,
            double trendShare, double priceImpactBps) {
        if (weights.length != instruments.size()) {
            throw new IllegalArgumentException("one weight per instrument expected");
        }
        this.engine = engine;
        this.random = random;
        this.trendShare = trendShare;
        this.impact = priceImpactBps / 10_000;
        int n = instruments.size();
        symbols = new String[n];
        sectors = new String[n];
        fairCents = new double[n];
        trend = new double[n];
        quoteIds = new long[n][2 * LEVELS];
        cumulativeWeight = new double[n];
        double total = 0;
        for (int i = 0; i < n; i++) {
            symbols[i] = instruments.get(i).symbol();
            sectors[i] = instruments.get(i).sector();
            fairCents[i] = instruments.get(i).startPriceCents();
            total += weights[i];
            cumulativeWeight[i] = total;
        }
    }

    /** Bots without trend followers or price impact (the milestone 3 behaviour). */
    MarketBots(MatchingEngine engine, List<Instrument> instruments, double[] weights, RandomGenerator random) {
        this(engine, instruments, weights, random, 0, 0);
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

    /**
     * News for a sector: every instrument in it moves by {@code move} (0.02 = +2%) and its maker
     * requotes at once. Returns the orders sent.
     */
    int applyNews(String sector, double move) {
        int sent = 0;
        for (int i = 0; i < symbols.length; i++) {
            if (sectors[i].equals(sector)) {
                moveFair(i, Math.log1p(move));
                sent += requote(i, false);
            }
        }
        return sent;
    }

    double fairCents(String symbol) {
        for (int i = 0; i < symbols.length; i++) {
            if (symbols[i].equals(symbol)) {
                return fairCents[i];
            }
        }
        throw new IllegalArgumentException("unknown symbol: " + symbol);
    }

    private int take(int i) {
        boolean followTrend = random.nextDouble() < trendShare && trend[i] != 0;
        Side side = followTrend
                ? (trend[i] > 0 ? Side.BUY : Side.SELL)
                : (random.nextBoolean() ? Side.BUY : Side.SELL);
        engine.submitMarket(symbols[i], side, 1 + random.nextLong(MAX_TAKER_SIZE));
        if (impact > 0) {
            moveFair(i, side == Side.BUY ? impact : -impact);
        }
        return 1;
    }

    private int requote(int i, boolean randomStep) {
        int sent = 0;
        long[] ids = quoteIds[i];
        for (int k = 0; k < ids.length; k++) {
            if (ids[k] != 0) {
                engine.cancel(symbols[i], ids[k]);
                ids[k] = 0;
                sent++;
            }
        }

        if (randomStep) {
            moveFair(i, random.nextGaussian() * FAIR_STEP);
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

    /** Moves the fair price by a log step and remembers the direction for trend followers. */
    private void moveFair(int i, double logStep) {
        fairCents[i] = Math.max(1, fairCents[i] * Math.exp(logStep));
        trend[i] = (1 - TREND_WEIGHT) * trend[i] + TREND_WEIGHT * logStep;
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

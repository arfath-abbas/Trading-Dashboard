package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import io.github.arfathabbas.trading.contracts.PriceBatch;
import java.util.List;
import java.util.concurrent.locks.LockSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One engine thread. It alone owns its {@link MatchingEngine} (the books for its share of the
 * instruments) and the bots that trade them, so nothing it touches needs a lock (#33).
 *
 * <p>The loop asks the {@link RateLimiter} how many orders it may send, lets the bots send them,
 * and rests briefly when it is ahead of the target rate. In stress mode (no limit) it never rests.
 * Every flush interval it publishes the prices that changed (#34), and every full-refresh interval
 * all of its prices. Milestone 6 adds a queue here for orders placed by users.
 */
final class EngineShard implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(EngineShard.class);
    private static final int MAX_BATCH = 1_000;
    private static final long IDLE_PARK_NANOS = 200_000;

    private final int index;
    private final MatchingEngine engine;
    private final MarketBots bots;
    private final RateLimiter limiter;
    private final PricePublisher pricePublisher;
    private final long flushIntervalNanos;
    private final long fullRefreshIntervalNanos;
    private volatile boolean running = true;
    // Written only by this shard's thread; volatile so stats readers see fresh values
    private volatile long ordersSent;
    private volatile long tradesMade;
    private long nextFlushNanos;
    private long nextFullRefreshNanos;
    private long priceSequence;

    /** @param bots may be null when bots are disabled */
    EngineShard(int index, MatchingEngine engine, MarketBots bots, RateLimiter limiter,
            PricePublisher pricePublisher, long flushIntervalNanos, long fullRefreshIntervalNanos) {
        this.index = index;
        this.engine = engine;
        this.bots = bots;
        this.limiter = limiter;
        this.pricePublisher = pricePublisher;
        this.flushIntervalNanos = flushIntervalNanos;
        this.fullRefreshIntervalNanos = fullRefreshIntervalNanos;
    }

    @Override
    public void run() {
        if (bots != null) {
            ordersSent += bots.quoteAll();
        }
        long now = System.nanoTime();
        nextFlushNanos = now;
        nextFullRefreshNanos = now;
        while (running) {
            now = System.nanoTime();
            if (now - nextFlushNanos >= 0) {
                publishPrices(now);
            }
            if (bots == null) {
                LockSupport.parkNanos(10 * IDLE_PARK_NANOS);
                continue;
            }
            long permitted = limiter.permitted(now);
            if (permitted <= 0) {
                LockSupport.parkNanos(IDLE_PARK_NANOS);
                continue;
            }
            long batch = Math.min(permitted, MAX_BATCH);
            long done = 0;
            while (done < batch && running) {
                done += safeStep();
            }
            limiter.recordSent(done);
            ordersSent += done;
        }
        log.info("Engine shard {} stopped after {} orders and {} trades", index, ordersSent, tradesMade);
    }

    /** Publishes the changed prices (all of them when a full refresh is due), split into batches. */
    void publishPrices(long now) {
        boolean full = now - nextFullRefreshNanos >= 0;
        if (full) {
            nextFullRefreshNanos = now + fullRefreshIntervalNanos;
        }
        nextFlushNanos = now + flushIntervalNanos;
        List<InstrumentPrice> prices = engine.drainPrices(full);
        for (int from = 0; from < prices.size(); from += PriceBatch.MAX_PRICES) {
            List<InstrumentPrice> chunk = prices.subList(from, Math.min(prices.size(), from + PriceBatch.MAX_PRICES));
            try {
                pricePublisher.publish(new PriceBatch(index, ++priceSequence, full, List.copyOf(chunk)));
            } catch (RuntimeException e) {
                log.warn("Could not publish prices from shard {}: {}", index, e.toString());
            }
        }
    }

    private int safeStep() {
        try {
            return Math.max(1, bots.step());
        } catch (RuntimeException e) {
            log.warn("Bot step failed in shard {}: {}", index, e.toString());
            return 1;
        }
    }

    /** Counts a trade made by this shard. Called on this shard's thread by its trade publisher. */
    void countTrade() {
        tradesMade++;
    }

    void stop() {
        running = false;
    }

    int index() {
        return index;
    }

    long ordersSent() {
        return ordersSent;
    }

    long tradesMade() {
        return tradesMade;
    }
}

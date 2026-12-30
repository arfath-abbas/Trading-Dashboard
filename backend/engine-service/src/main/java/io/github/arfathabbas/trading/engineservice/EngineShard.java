package io.github.arfathabbas.trading.engineservice;

import java.util.concurrent.locks.LockSupport;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One engine thread. It alone owns its {@link MatchingEngine} (the books for its share of the
 * instruments) and the bots that trade them, so nothing it touches needs a lock (#33).
 *
 * <p>The loop asks the {@link RateLimiter} how many orders it may send, lets the bots send them,
 * and rests briefly when it is ahead of the target rate. In stress mode (no limit) it never rests.
 * Milestone 6 adds a queue here for orders placed by users.
 */
final class EngineShard implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(EngineShard.class);
    private static final int MAX_BATCH = 1_000;
    private static final long IDLE_PARK_NANOS = 200_000;

    private final int index;
    private final MatchingEngine engine;
    private final MarketBots bots;
    private final RateLimiter limiter;
    private volatile boolean running = true;
    // Written only by this shard's thread; volatile so stats readers see fresh values
    private volatile long ordersSent;
    private volatile long tradesMade;

    /** @param bots may be null when bots are disabled */
    EngineShard(int index, MatchingEngine engine, MarketBots bots, RateLimiter limiter) {
        this.index = index;
        this.engine = engine;
        this.bots = bots;
        this.limiter = limiter;
    }

    @Override
    public void run() {
        if (bots != null) {
            ordersSent += bots.quoteAll();
        }
        while (running) {
            if (bots == null) {
                LockSupport.parkNanos(10 * IDLE_PARK_NANOS);
                continue;
            }
            long permitted = limiter.permitted(System.nanoTime());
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

    MatchingEngine engine() {
        return engine;
    }
}

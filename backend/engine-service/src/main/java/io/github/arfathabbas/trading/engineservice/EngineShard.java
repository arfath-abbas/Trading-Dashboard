package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.BookDepth;
import io.github.arfathabbas.trading.contracts.DepthBatch;
import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import io.github.arfathabbas.trading.contracts.OrderCommand;
import io.github.arfathabbas.trading.contracts.PriceBatch;
import java.util.List;
import java.util.Queue;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.concurrent.locks.LockSupport;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * One engine thread. It alone owns its {@link MatchingEngine} (the books for its share of the
 * instruments), the bots that trade them and its users' orders, so nothing it touches needs a
 * lock (#33).
 *
 * <p>Each loop it first carries out users' commands and news from its queues (other threads only
 * add to the queues, #37), then asks the {@link RateLimiter} how many orders the bots may send, and
 * rests briefly when it is ahead of the target rate. In stress mode (no limit) it never rests.
 * On their own schedules it publishes the prices that changed (#34) and the order books that
 * changed (#40), plus everything every full-refresh interval.
 */
final class EngineShard implements Runnable {

    private static final Logger log = LoggerFactory.getLogger(EngineShard.class);
    private static final int MAX_BATCH = 1_000;
    private static final long IDLE_PARK_NANOS = 200_000;

    /** A sector news event for this shard's bots. */
    record News(String sector, double move) {
    }

    /** One periodic feed: when it is next due, and when everything is next due. */
    private static final class Schedule {
        final long intervalNanos;
        final long fullIntervalNanos;
        long next;
        long nextFull;
        long sequence;

        Schedule(EngineProperties.Feed feed) {
            this.intervalNanos = feed.flushInterval().toNanos();
            this.fullIntervalNanos = feed.fullRefreshInterval().toNanos();
        }

        boolean due(long now) {
            return now - next >= 0;
        }

        /** Moves to the next slot; returns true if this one should send everything. */
        boolean advance(long now) {
            next = now + intervalNanos;
            boolean full = now - nextFull >= 0;
            if (full) {
                nextFull = now + fullIntervalNanos;
            }
            return full;
        }
    }

    private final int index;
    private final MatchingEngine engine;
    private final MarketBots bots;
    private final UserOrders userOrders;
    private final RateLimiter limiter;
    private final PricePublisher pricePublisher;
    private final DepthPublisher depthPublisher;
    private final Schedule prices;
    private final Schedule depth;
    private final Queue<OrderCommand> commands = new ConcurrentLinkedQueue<>();
    private final Queue<News> news = new ConcurrentLinkedQueue<>();
    private volatile Thread thread;
    private volatile boolean running = true;
    // Written only by this shard's thread; volatile so stats readers see fresh values
    private volatile long ordersSent;
    private volatile long tradesMade;

    /** @param bots may be null when bots are disabled */
    EngineShard(int index, MatchingEngine engine, MarketBots bots, UserOrders userOrders, RateLimiter limiter,
            EnginePublishers publishers, EngineProperties.Feed priceFeed, EngineProperties.Feed depthFeed) {
        this.index = index;
        this.engine = engine;
        this.bots = bots;
        this.userOrders = userOrders;
        this.limiter = limiter;
        this.pricePublisher = publishers.prices();
        this.depthPublisher = publishers.depth();
        this.prices = new Schedule(priceFeed);
        this.depth = new Schedule(depthFeed);
    }

    /** Queues a user's command for this shard's thread; safe to call from any thread. */
    void submit(OrderCommand command) {
        commands.add(command);
        wake();
    }

    /** Queues a news event for this shard's bots; safe to call from any thread. */
    void announce(News event) {
        news.add(event);
        wake();
    }

    @Override
    public void run() {
        thread = Thread.currentThread();
        if (bots != null) {
            ordersSent += bots.quoteAll();
        }
        long now = System.nanoTime();
        prices.next = prices.nextFull = now;
        depth.next = depth.nextFull = now;
        while (running) {
            runQueued();
            now = System.nanoTime();
            if (prices.due(now)) {
                publishPrices(now);
            }
            if (depth.due(now)) {
                publishDepth(now);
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

    /** Carries out the users' commands and news waiting in the queues. */
    void runQueued() {
        OrderCommand command;
        while ((command = commands.poll()) != null) {
            try {
                userOrders.handle(command);
                ordersSent++;
            } catch (RuntimeException e) {
                log.warn("User command {} failed in shard {}: {}", command.orderRef(), index, e.toString());
            }
        }
        News event;
        while ((event = news.poll()) != null) {
            if (bots != null) {
                ordersSent += bots.applyNews(event.sector(), event.move());
            }
        }
    }

    /** Publishes the changed prices (all of them when a full refresh is due), split into batches. */
    void publishPrices(long now) {
        boolean full = prices.advance(now);
        List<InstrumentPrice> rows = engine.drainPrices(full);
        publishInChunks(rows, PriceBatch.MAX_PRICES,
                chunk -> pricePublisher.publish(new PriceBatch(index, ++prices.sequence, full, chunk)));
    }

    /** Publishes the order books that changed (all of them when a full refresh is due), split into batches. */
    void publishDepth(long now) {
        boolean full = depth.advance(now);
        List<BookDepth> books = engine.drainDepth(full);
        publishInChunks(books, DepthBatch.MAX_BOOKS,
                chunk -> depthPublisher.publish(new DepthBatch(index, ++depth.sequence, full, chunk)));
    }

    private <T> void publishInChunks(List<T> items, int size, Consumer<List<T>> publish) {
        for (int from = 0; from < items.size(); from += size) {
            try {
                publish.accept(List.copyOf(items.subList(from, Math.min(items.size(), from + size))));
            } catch (RuntimeException e) {
                log.warn("Could not publish from shard {}: {}", index, e.toString());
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
        wake();
    }

    private void wake() {
        Thread t = thread;
        if (t != null) {
            LockSupport.unpark(t);
        }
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

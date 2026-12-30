package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instrument;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Random;
import java.util.SplittableRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * Splits the instruments across {@code engine.shards} single-threaded {@link EngineShard}s and runs
 * them (#33). Instrument {@code i} goes to shard {@code i % shards}, so busy and quiet instruments
 * spread evenly. Each shard hands out order ids {@code shard + 1, shard + 1 + shards, ...}, so ids
 * never clash between shards.
 *
 * <p>Which instruments are busy is chosen once from the bot seed (#16). The engine's start time is
 * its run id, stamped on every trade so trade ids from different runs never clash.
 */
public class ShardedEngine implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ShardedEngine.class);
    private static final long STOP_TIMEOUT_MS = 5_000;

    private final List<EngineShard> shards = new ArrayList<>();
    private final List<Thread> threads = new ArrayList<>();
    private volatile boolean running;

    public ShardedEngine(List<Instrument> instruments, EngineProperties properties, TradePublisher publisher,
            PricePublisher pricePublisher, Clock clock) {
        int shardCount = properties.shards();
        EngineProperties.Bots bots = properties.bots();
        double[] weights = activityWeights(instruments.size(), bots);
        long runId = clock.millis();
        long flushNanos = properties.prices().flushInterval().toNanos();
        long fullRefreshNanos = properties.prices().fullRefreshInterval().toNanos();

        for (int s = 0; s < shardCount; s++) {
            List<Instrument> mine = new ArrayList<>();
            List<Double> myWeights = new ArrayList<>();
            for (int i = s; i < instruments.size(); i += shardCount) {
                mine.add(instruments.get(i));
                myWeights.add(weights[i]);
            }

            EngineShard[] holder = new EngineShard[1];
            TradePublisher counting = trade -> {
                holder[0].countTrade();
                publisher.publish(trade);
            };
            MatchingEngine engine = new MatchingEngine(mine, counting, clock, s + 1, shardCount, runId);
            MarketBots shardBots = bots.enabled()
                    ? new MarketBots(engine, mine, myWeights.stream().mapToDouble(Double::doubleValue).toArray(),
                            new SplittableRandom(bots.seed() + s))
                    : null;
            RateLimiter limiter = new RateLimiter(bots.ordersPerSecond() / (double) shardCount);
            holder[0] = new EngineShard(s, engine, shardBots, limiter, pricePublisher, flushNanos, fullRefreshNanos);
            shards.add(holder[0]);
        }
    }

    /** Weight per instrument: {@code busyWeight} for the busy ones, 1 for the rest. */
    static double[] activityWeights(int count, EngineProperties.Bots bots) {
        double[] weights = new double[count];
        Arrays.fill(weights, 1);
        List<Integer> order = new ArrayList<>(count);
        for (int i = 0; i < count; i++) {
            order.add(i);
        }
        Collections.shuffle(order, new Random(bots.seed()));
        int busy = Math.min(bots.busyInstruments(), count);
        for (int i = 0; i < busy; i++) {
            weights[order.get(i)] = bots.busyWeight();
        }
        return weights;
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        for (EngineShard shard : shards) {
            Thread thread = new Thread(shard, "engine-shard-" + shard.index());
            threads.add(thread);
            thread.start();
        }
        running = true;
        log.info("Started {} engine shards", shards.size());
    }

    @Override
    public synchronized void stop() {
        if (!running) {
            return;
        }
        shards.forEach(EngineShard::stop);
        for (Thread thread : threads) {
            try {
                thread.join(STOP_TIMEOUT_MS);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                break;
            }
        }
        threads.clear();
        running = false;
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    /** Orders sent by all shards since start (limit, market and cancel each count). */
    public long ordersSent() {
        return shards.stream().mapToLong(EngineShard::ordersSent).sum();
    }

    /** Trades made by all shards since start. */
    public long tradesMade() {
        return shards.stream().mapToLong(EngineShard::tradesMade).sum();
    }

    public int shardCount() {
        return shards.size();
    }
}

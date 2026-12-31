package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.OrderCommand;
import io.github.arfathabbas.trading.contracts.OrderEvent;
import java.time.Clock;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Random;
import java.util.SplittableRandom;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/**
 * Splits the instruments across {@code engine.shards} single-threaded {@link EngineShard}s and runs
 * them (#33). Instrument {@code i} goes to shard {@code i % shards}, so busy and quiet instruments
 * spread evenly. Each shard hands out order ids {@code shard + 1, shard + 1 + shards, ...}, so ids
 * never clash between shards. Users' commands are routed to the shard that owns the instrument;
 * news goes to every shard.
 *
 * <p>Which instruments are busy is chosen once from the bot seed (#16). The engine's start time is
 * its run id, stamped on every trade so trade ids from different runs never clash, and announced
 * with an ENGINE_STARTED event so the gateway can close orders the previous run held (#19).
 *
 * <p>Starts before, and stops after, the Kafka listeners (lower lifecycle phase), so no command
 * arrives before the shards run.
 */
public class ShardedEngine implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger(ShardedEngine.class);
    private static final long STOP_TIMEOUT_MS = 5_000;

    private final List<EngineShard> shards = new ArrayList<>();
    private final Map<String, EngineShard> shardBySymbol = new HashMap<>();
    private final List<Thread> threads = new ArrayList<>();
    private final OrderEventPublisher orderEvents;
    private final Clock clock;
    private final long runId;
    private volatile boolean running;

    public ShardedEngine(List<Instrument> instruments, EngineProperties properties, EnginePublishers publishers,
            Clock clock) {
        this.orderEvents = publishers.orderEvents();
        this.clock = clock;
        this.runId = clock.millis();
        int shardCount = properties.shards();
        EngineProperties.Bots bots = properties.bots();
        double[] weights = activityWeights(instruments.size(), bots);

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
                publishers.trades().publish(trade);
            };
            MatchingEngine engine = new MatchingEngine(mine, counting, clock, s + 1, shardCount, runId);
            MarketBots shardBots = bots.enabled()
                    ? new MarketBots(engine, mine, myWeights.stream().mapToDouble(Double::doubleValue).toArray(),
                            new SplittableRandom(bots.seed() + s), bots.trendShare(), bots.priceImpactBps())
                    : null;
            UserOrders userOrders = new UserOrders(engine, orderEvents::publish);
            RateLimiter limiter = new RateLimiter(bots.ordersPerSecond() / (double) shardCount);
            holder[0] = new EngineShard(s, engine, shardBots, userOrders, limiter, publishers,
                    properties.prices(), properties.depth());
            shards.add(holder[0]);
            mine.forEach(instrument -> shardBySymbol.put(instrument.symbol(), holder[0]));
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

    /** Hands a user's command to the shard that owns its instrument; any thread may call this. */
    public void submit(OrderCommand command) {
        EngineShard shard = command.symbol() == null ? null : shardBySymbol.get(command.symbol());
        if (shard == null) {
            orderEvents.publish(OrderEvent.rejected(command, "Unknown instrument", runId, clock.instant()));
            return;
        }
        shard.submit(command);
    }

    /** Sector news for every shard (each moves its own instruments in that sector); any thread may call this. */
    public void announce(String sector, double move) {
        EngineShard.News news = new EngineShard.News(sector, move);
        shards.forEach(shard -> shard.announce(news));
    }

    @Override
    public synchronized void start() {
        if (running) {
            return;
        }
        orderEvents.publish(OrderEvent.engineStarted(runId, clock.instant()));
        for (EngineShard shard : shards) {
            Thread thread = new Thread(shard, "engine-shard-" + shard.index());
            threads.add(thread);
            thread.start();
        }
        running = true;
        log.info("Started {} engine shards (run {})", shards.size(), runId);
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

    @Override
    public int getPhase() {
        return 0;
    }

    public long runId() {
        return runId;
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

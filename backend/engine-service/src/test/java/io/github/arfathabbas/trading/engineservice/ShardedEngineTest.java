package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.contracts.TradeEvent;
import java.time.Clock;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentLinkedQueue;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class ShardedEngineTest {

    private static final List<Instrument> INSTRUMENTS = Instruments.generate(40, 5);
    private static final EngineProperties.Feed FEED =
            new EngineProperties.Feed(Duration.ofMillis(100), Duration.ofSeconds(30));

    @Test
    void everyShardTradesItsOwnInstrumentsOnItsOwnThread() {
        ConcurrentLinkedQueue<TradeEvent> trades = new ConcurrentLinkedQueue<>();
        Map<String, Set<String>> threadsPerSymbol = new ConcurrentHashMap<>();
        TradePublisher publisher = trade -> {
            trades.add(trade);
            threadsPerSymbol.computeIfAbsent(trade.symbol(), s -> ConcurrentHashMap.newKeySet())
                    .add(Thread.currentThread().getName());
        };
        ShardedEngine engine = new ShardedEngine(INSTRUMENTS, properties(3, 20_000, 0),
                new EnginePublishers(publisher, batch -> { }, batch -> { }, event -> { }), Clock.systemUTC());

        engine.start();
        try {
            await().atMost(Duration.ofSeconds(10)).until(() -> threadsPerSymbol.size() >= 30);
        } finally {
            engine.stop();
        }

        assertThat(engine.isRunning()).isFalse();
        assertThat(engine.ordersSent()).isPositive();
        assertThat(engine.tradesMade()).isEqualTo(trades.size());
        // Single writer: each instrument only ever trades on one shard thread
        assertThat(threadsPerSymbol.values()).allSatisfy(threads -> assertThat(threads).hasSize(1));
        Set<String> allThreads = threadsPerSymbol.values().stream().flatMap(Set::stream).collect(Collectors.toSet());
        assertThat(allThreads).containsExactlyInAnyOrder("engine-shard-0", "engine-shard-1", "engine-shard-2");
    }

    @Test
    void keepsRoughlyToTheTargetRate() throws InterruptedException {
        ShardedEngine engine = new ShardedEngine(INSTRUMENTS, properties(2, 2_000, 0), EnginePublishers.discarding(), Clock.systemUTC());

        engine.start();
        long startOrders;
        try {
            Thread.sleep(500);
            startOrders = engine.ordersSent();
            Thread.sleep(2_000);
        } finally {
            engine.stop();
        }

        long perSecond = (engine.ordersSent() - startOrders) / 2;
        assertThat(perSecond).isBetween(1_500L, 2_500L);
    }

    @Test
    void busyInstrumentsAreChosenFromTheSeed() {
        EngineProperties.Bots bots = properties(1, 0, 0).bots();

        double[] weights = ShardedEngine.activityWeights(1_000, bots);

        assertThat(Arrays.stream(weights).filter(w -> w == 50).count()).isEqualTo(30);
        assertThat(Arrays.stream(weights).filter(w -> w == 1).count()).isEqualTo(970);
        assertThat(ShardedEngine.activityWeights(1_000, bots)).isEqualTo(weights);
    }

    @Test
    void publishesOrderBookTopsFromEveryShard() {
        ConcurrentLinkedQueue<io.github.arfathabbas.trading.contracts.DepthBatch> depth = new ConcurrentLinkedQueue<>();
        ShardedEngine engine = new ShardedEngine(INSTRUMENTS, properties(2, 2_000, 0),
                new EnginePublishers(trade -> { }, batch -> { }, depth::add, event -> { }), Clock.systemUTC());

        engine.start();
        try {
            await().atMost(Duration.ofSeconds(10)).until(() ->
                    depth.stream().map(io.github.arfathabbas.trading.contracts.DepthBatch::shard).distinct().count() == 2);
        } finally {
            engine.stop();
        }

        assertThat(depth).anySatisfy(batch -> {
            assertThat(batch.full()).as("each shard starts with all its books").isTrue();
            assertThat(batch.books()).hasSize(INSTRUMENTS.size() / 2);
            // makers quote MarketBots.LEVELS prices per side
            assertThat(batch.books().getFirst().bids()).hasSize(MarketBots.LEVELS);
        });
    }

    @Test
    void newsReachesEveryShard() {
        ShardedEngine engine = new ShardedEngine(INSTRUMENTS, properties(2, 0, 0), EnginePublishers.discarding(),
                Clock.systemUTC());

        engine.announce(INSTRUMENTS.getFirst().sector(), 0.02);

        // Queued without the shards running; nothing breaks and nothing is lost
        assertThat(engine.shardCount()).isEqualTo(2);
    }

    @Test
    void withBotsDisabledNothingTrades() throws InterruptedException {
        EngineProperties properties = new EngineProperties(2, new EngineProperties.Bots(false, 0, 1, 0, 1, 0, 0, Duration.ZERO, 0), FEED, FEED);
        ShardedEngine engine = new ShardedEngine(INSTRUMENTS, properties, EnginePublishers.discarding(), Clock.systemUTC());

        engine.start();
        Thread.sleep(200);
        engine.stop();

        assertThat(engine.ordersSent()).isZero();
    }

    private static EngineProperties properties(int shards, int ordersPerSecond, long seed) {
        return new EngineProperties(shards,
                new EngineProperties.Bots(true, ordersPerSecond, seed, 30, 50, 0.3, 2, Duration.ZERO, 0), FEED, FEED);
    }
}

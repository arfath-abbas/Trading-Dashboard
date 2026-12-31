package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arfathabbas.trading.contracts.BookDepth;
import io.github.arfathabbas.trading.contracts.DepthBatch;
import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.contracts.PriceBatch;
import io.github.arfathabbas.trading.engine.Side;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EngineShardTest {

    private static final long SECOND = 1_000_000_000L;
    private static final List<Instrument> INSTRUMENTS = Instruments.generate(2_500, 3);
    private static final EngineProperties.Feed FEED =
            new EngineProperties.Feed(Duration.ofMillis(100), Duration.ofSeconds(30));
    private static final EngineProperties.Feed DEPTH_FEED =
            new EngineProperties.Feed(Duration.ofMillis(500), Duration.ofSeconds(60));

    private final List<PriceBatch> batches = new ArrayList<>();
    private final List<DepthBatch> depthBatches = new ArrayList<>();
    private final MatchingEngine engine = new MatchingEngine(INSTRUMENTS, trade -> { }, Clock.systemUTC());
    private final EngineShard shard =
            new EngineShard(4, engine, null, new UserOrders(engine, event -> { }), new RateLimiter(0),
                    new EnginePublishers(trade -> { }, batches::add, depthBatches::add, event -> { }), FEED, DEPTH_FEED);

    @Test
    void firstPublishSendsEveryInstrumentSplitIntoBatchesOfAtMostAThousand() {
        shard.publishPrices(0);

        assertThat(batches).extracting(b -> b.prices().size()).containsExactly(1_000, 1_000, 500);
        assertThat(batches).extracting(PriceBatch::sequence).containsExactly(1L, 2L, 3L);
        assertThat(batches).allSatisfy(b -> {
            assertThat(b.full()).isTrue();
            assertThat(b.shard()).isEqualTo(4);
        });
    }

    @Test
    void laterPublishesSendOnlyChangesUntilTheNextFullRefresh() {
        shard.publishPrices(0);
        batches.clear();

        shard.publishPrices(SECOND);
        assertThat(batches).as("nothing changed").isEmpty();

        engine.submitLimit(INSTRUMENTS.get(7).symbol(), Side.BUY, 100, 1);
        shard.publishPrices(2 * SECOND);
        assertThat(batches).singleElement().satisfies(b -> {
            assertThat(b.full()).isFalse();
            assertThat(b.prices()).singleElement().satisfies(p -> assertThat(p.symbol()).isEqualTo(INSTRUMENTS.get(7).symbol()));
        });

        batches.clear();
        shard.publishPrices(31 * SECOND);
        assertThat(batches).hasSize(3).allSatisfy(b -> assertThat(b.full()).isTrue());
    }

    @Test
    void depthStartsWithEveryBookThenOnlyChangedOnes() {
        shard.publishDepth(0);
        assertThat(depthBatches).extracting(b -> b.books().size()).containsExactly(500, 500, 500, 500, 500);
        depthBatches.clear();

        String symbol = INSTRUMENTS.get(3).symbol();
        engine.submitLimit(symbol, Side.BUY, 100, 7);
        engine.submitLimit(symbol, Side.BUY, 100, 3);
        engine.submitLimit(symbol, Side.SELL, 120, 5);
        shard.publishDepth(SECOND);

        assertThat(depthBatches).singleElement().satisfies(b -> {
            assertThat(b.full()).isFalse();
            BookDepth book = b.books().getFirst();
            assertThat(book.symbol()).isEqualTo(symbol);
            assertThat(book.bids()).containsExactly(new BookDepth.Level(100, 10, 2));
            assertThat(book.asks()).containsExactly(new BookDepth.Level(120, 5, 1));
        });
    }

    @Test
    void queuedUserCommandsRunOnTheShard() {
        List<io.github.arfathabbas.trading.contracts.OrderEvent> events = new ArrayList<>();
        EngineShard withEvents = new EngineShard(0, engine, null, new UserOrders(engine, events::add), new RateLimiter(0),
                EnginePublishers.discarding(), FEED, DEPTH_FEED);

        withEvents.submit(io.github.arfathabbas.trading.contracts.OrderCommand.place("r1", "a1", INSTRUMENTS.get(1).symbol(),
                io.github.arfathabbas.trading.contracts.OrderSide.BUY, io.github.arfathabbas.trading.contracts.OrderType.LIMIT,
                100, 1, java.time.Instant.now()));
        withEvents.runQueued();

        assertThat(events).singleElement().satisfies(e ->
                assertThat(e.kind()).isEqualTo(io.github.arfathabbas.trading.contracts.OrderEvent.Kind.ACCEPTED));
    }
}

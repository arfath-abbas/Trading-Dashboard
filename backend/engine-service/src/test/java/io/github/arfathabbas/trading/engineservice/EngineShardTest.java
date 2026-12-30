package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.contracts.PriceBatch;
import io.github.arfathabbas.trading.engine.Side;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class EngineShardTest {

    private static final long SECOND = 1_000_000_000L;
    private static final List<Instrument> INSTRUMENTS = Instruments.generate(2_500, 3);

    private final List<PriceBatch> batches = new ArrayList<>();
    private final MatchingEngine engine = new MatchingEngine(INSTRUMENTS, trade -> { }, Clock.systemUTC());
    private final EngineShard shard =
            new EngineShard(4, engine, null, new UserOrders(engine, event -> { }), new RateLimiter(0), batches::add,
                    SECOND / 10, 30 * SECOND);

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
}

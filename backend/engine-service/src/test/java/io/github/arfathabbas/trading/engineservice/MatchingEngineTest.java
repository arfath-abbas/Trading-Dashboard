package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.TradeEvent;
import io.github.arfathabbas.trading.engine.Side;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class MatchingEngineTest {

    private static final Instant NOW = Instant.parse("2026-12-30T10:00:00Z");

    private final List<TradeEvent> published = new ArrayList<>();
    private final MatchingEngine engine = new MatchingEngine(
            List.of(new Instrument("NOVA", "Nova Robotics plc", "Technology", 10_000)),
            published::add,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void publishesEachTradeWithSymbolAndTime() {
        engine.submitLimit("NOVA", Side.SELL, 10_050, 10);

        List<TradeEvent> trades = engine.submitLimit("NOVA", Side.BUY, 10_100, 4);

        TradeEvent expected = new TradeEvent("NOVA", 1, 10_050, 4, NOW);
        assertThat(trades).containsExactly(expected);
        assertThat(published).containsExactly(expected);
    }

    @Test
    void lastPriceStartsAtTheInstrumentsStartPriceThenFollowsTrades() {
        assertThat(engine.lastPriceCents("NOVA")).isEqualTo(10_000);

        engine.submitLimit("NOVA", Side.BUY, 9_990, 5);
        engine.submitLimit("NOVA", Side.SELL, 9_900, 5);

        assertThat(engine.lastPriceCents("NOVA")).isEqualTo(9_990);
    }

    @Test
    void ordersThatDoNotTradePublishNothing() {
        assertThat(engine.submitLimit("NOVA", Side.BUY, 9_000, 5)).isEmpty();
        assertThat(published).isEmpty();
    }

    @Test
    void rejectsUnknownSymbols() {
        assertThatIllegalArgumentException().isThrownBy(() -> engine.submitLimit("NOPE", Side.BUY, 100, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> engine.lastPriceCents("NOPE"));
    }
}

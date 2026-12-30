package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.InstrumentPrice;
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
            List.of(
                    new Instrument("NOVA", "Nova Robotics plc", "Technology", 10_000),
                    new Instrument("ZETA", "Zeta Energy plc", "Energy", 500)),
            published::add,
            Clock.fixed(NOW, ZoneOffset.UTC));

    @Test
    void limitOrderPublishesEachTradeWithSymbolAndTime() {
        engine.submitLimit("NOVA", Side.SELL, 10_050, 10);

        OrderResult result = engine.submitLimit("NOVA", Side.BUY, 10_100, 4);

        TradeEvent expected = new TradeEvent("NOVA", NOW.toEpochMilli(), 1, 10_050, 4, NOW);
        assertThat(result.trades()).containsExactly(expected);
        assertThat(result.leftoverQuantity()).isZero();
        assertThat(published).containsExactly(expected);
    }

    @Test
    void marketOrderReportsWhatCouldNotBeFilled() {
        engine.submitLimit("NOVA", Side.SELL, 10_050, 3);

        OrderResult result = engine.submitMarket("NOVA", Side.BUY, 5);

        assertThat(result.trades()).extracting(TradeEvent::quantity).containsExactly(3L);
        assertThat(result.leftoverQuantity()).isEqualTo(2);
        assertThat(engine.restingOrderCount("NOVA")).isZero();
    }

    @Test
    void cancelRemovesAWaitingOrder() {
        OrderResult waiting = engine.submitLimit("NOVA", Side.BUY, 9_000, 5);

        assertThat(engine.cancel("NOVA", waiting.orderId())).isTrue();
        assertThat(engine.cancel("NOVA", waiting.orderId())).isFalse();
        assertThat(engine.restingOrderCount("NOVA")).isZero();
    }

    @Test
    void eachOrderGetsANewIdAcrossInstruments() {
        long first = engine.submitLimit("NOVA", Side.BUY, 9_000, 5).orderId();
        long second = engine.submitLimit("ZETA", Side.BUY, 400, 5).orderId();

        assertThat(second).isGreaterThan(first);
    }

    @Test
    void orderIdsFollowTheConfiguredStartAndStep() {
        MatchingEngine shard = new MatchingEngine(
                List.of(new Instrument("NOVA", "Nova Robotics plc", "Technology", 10_000)),
                published::add, Clock.fixed(NOW, ZoneOffset.UTC), 2, 3, 99);

        assertThat(shard.submitLimit("NOVA", Side.BUY, 9_000, 1).orderId()).isEqualTo(2);
        assertThat(shard.submitLimit("NOVA", Side.BUY, 9_000, 1).orderId()).isEqualTo(5);
        assertThat(shard.submitMarket("NOVA", Side.SELL, 1).orderId()).isEqualTo(8);
    }

    @Test
    void tradesAreTaggedWithTheirOwnInstrument() {
        engine.submitLimit("ZETA", Side.SELL, 500, 5);
        engine.submitLimit("ZETA", Side.BUY, 500, 5);

        assertThat(published).extracting(TradeEvent::symbol).containsExactly("ZETA");
        assertThat(engine.lastPriceCents("ZETA")).isEqualTo(500);
        assertThat(engine.lastPriceCents("NOVA")).isEqualTo(10_000);
    }

    @Test
    void lastPriceFollowsTrades() {
        engine.submitLimit("NOVA", Side.BUY, 9_990, 5);
        engine.submitLimit("NOVA", Side.SELL, 9_900, 5);

        assertThat(engine.lastPriceCents("NOVA")).isEqualTo(9_990);
    }

    @Test
    void ordersThatDoNotTradePublishNothing() {
        assertThat(engine.submitLimit("NOVA", Side.BUY, 9_000, 5).trades()).isEmpty();
        assertThat(published).isEmpty();
    }

    @Test
    void priceFeedReportsOnlyChangedInstrumentsWithLatestState() {
        assertThat(engine.drainPrices(false)).isEmpty();

        engine.submitLimit("NOVA", Side.SELL, 10_050, 10);
        engine.submitLimit("NOVA", Side.BUY, 10_050, 4);
        engine.submitLimit("NOVA", Side.BUY, 10_050, 1);
        engine.submitLimit("NOVA", Side.BUY, 9_900, 7);

        assertThat(engine.drainPrices(false)).containsExactly(
                new InstrumentPrice("NOVA", 10_050, 1, 5, 2, 9_900, 10_050, NOW));
        assertThat(engine.drainPrices(false)).as("changes are forgotten once drained").isEmpty();
    }

    @Test
    void cancellingTheBestOfferChangesThePriceFeed() {
        OrderResult sell = engine.submitLimit("ZETA", Side.SELL, 510, 5);
        engine.submitLimit("ZETA", Side.SELL, 520, 5);
        engine.drainPrices(false);

        engine.cancel("ZETA", sell.orderId());

        assertThat(engine.drainPrices(false)).extracting(InstrumentPrice::bestAskCents).containsExactly(520L);
    }

    @Test
    void fullDrainIncludesQuietInstrumentsAtTheirStartPrice() {
        assertThat(engine.drainPrices(true)).containsExactly(
                new InstrumentPrice("NOVA", 10_000, 0, 0, 0, 0, 0, NOW),
                new InstrumentPrice("ZETA", 500, 0, 0, 0, 0, 0, NOW));
    }

    @Test
    void rejectsUnknownSymbols() {
        assertThatIllegalArgumentException().isThrownBy(() -> engine.submitLimit("NOPE", Side.BUY, 100, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> engine.submitMarket("NOPE", Side.BUY, 1));
        assertThatIllegalArgumentException().isThrownBy(() -> engine.cancel("NOPE", 1));
        assertThatIllegalArgumentException().isThrownBy(() -> engine.lastPriceCents("NOPE"));
    }
}

package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.contracts.TradeEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;
import java.util.SplittableRandom;
import java.util.stream.Collectors;
import org.junit.jupiter.api.Test;

class MarketBotsTest {

    private static final List<Instrument> INSTRUMENTS = Instruments.generate(20, 1);
    private static final int BUSY = 0;

    @Test
    void quoteAllGivesEveryBookOffersOnBothSides() {
        List<TradeEvent> trades = new ArrayList<>();
        MatchingEngine engine = engine(trades);
        MarketBots bots = new MarketBots(engine, INSTRUMENTS, evenWeights(), new SplittableRandom(1));

        int sent = bots.quoteAll();

        assertThat(sent).isEqualTo(INSTRUMENTS.size() * 2 * MarketBots.LEVELS);
        assertThat(trades).as("makers alone never trade with each other").isEmpty();
        INSTRUMENTS.forEach(i -> assertThat(engine.restingOrderCount(i.symbol())).isEqualTo(2 * MarketBots.LEVELS));
    }

    @Test
    void takersTradeWithMakersAndBooksStayBounded() {
        List<TradeEvent> trades = new ArrayList<>();
        MatchingEngine engine = engine(trades);
        MarketBots bots = new MarketBots(engine, INSTRUMENTS, evenWeights(), new SplittableRandom(2));

        bots.quoteAll();
        for (int i = 0; i < 20_000; i++) {
            bots.step();
        }

        assertThat(trades).hasSizeGreaterThan(5_000);
        assertThat(trades).allSatisfy(t -> assertThat(t.priceCents()).isPositive());
        INSTRUMENTS.forEach(i -> assertThat(engine.restingOrderCount(i.symbol())).isLessThanOrEqualTo(2 * MarketBots.LEVELS));
    }

    @Test
    void pricesDriftButStayNearTheirStart() {
        List<TradeEvent> trades = new ArrayList<>();
        MatchingEngine engine = engine(trades);
        MarketBots bots = new MarketBots(engine, INSTRUMENTS, evenWeights(), new SplittableRandom(3));

        bots.quoteAll();
        for (int i = 0; i < 20_000; i++) {
            bots.step();
        }

        for (Instrument instrument : INSTRUMENTS) {
            double ratio = engine.lastPriceCents(instrument.symbol()) / (double) instrument.startPriceCents();
            // ~500 requotes of ~0.05% each: typically within a few percent, never a crash or a doubling
            assertThat(ratio).as(instrument.symbol()).isBetween(0.7, 1.3);
        }
        assertThat(INSTRUMENTS).anySatisfy(i ->
                assertThat(engine.lastPriceCents(i.symbol())).isNotEqualTo(i.startPriceCents()));
    }

    @Test
    void busyInstrumentsTradeFarMoreOften() {
        double[] weights = evenWeights();
        weights[BUSY] = 50;
        List<TradeEvent> trades = new ArrayList<>();
        MarketBots bots = new MarketBots(engine(trades), INSTRUMENTS, weights, new SplittableRandom(4));

        bots.quoteAll();
        for (int i = 0; i < 20_000; i++) {
            bots.step();
        }

        Map<String, Long> perSymbol = trades.stream().collect(Collectors.groupingBy(TradeEvent::symbol, Collectors.counting()));
        long busy = perSymbol.get(INSTRUMENTS.get(BUSY).symbol());
        double quietAverage = perSymbol.entrySet().stream()
                .filter(e -> !e.getKey().equals(INSTRUMENTS.get(BUSY).symbol()))
                .mapToLong(Map.Entry::getValue).average().orElseThrow();
        assertThat(busy).isGreaterThan((long) (20 * quietAverage));
    }

    @Test
    void sameSeedGivesTheSameTrades() {
        assertThat(run(9)).isEqualTo(run(9));
    }

    private static List<TradeEvent> run(long seed) {
        List<TradeEvent> trades = new ArrayList<>();
        MarketBots bots = new MarketBots(engine(trades), INSTRUMENTS, evenWeights(), new SplittableRandom(seed));
        bots.quoteAll();
        for (int i = 0; i < 2_000; i++) {
            bots.step();
        }
        return trades;
    }

    private static MatchingEngine engine(List<TradeEvent> trades) {
        return new MatchingEngine(INSTRUMENTS, trades::add, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    }

    private static double[] evenWeights() {
        double[] weights = new double[INSTRUMENTS.size()];
        Arrays.fill(weights, 1);
        return weights;
    }
}

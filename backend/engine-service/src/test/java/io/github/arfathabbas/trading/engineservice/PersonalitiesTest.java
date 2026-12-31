package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.Instruments;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.SplittableRandom;
import org.junit.jupiter.api.Test;

/** Trend followers, price impact and sector news (#15). */
class PersonalitiesTest {

    private static final List<Instrument> INSTRUMENTS = Instruments.generate(60, 11);

    private static MarketBots bots(MatchingEngine engine, double trendShare, double impactBps, long seed) {
        double[] weights = new double[INSTRUMENTS.size()];
        Arrays.fill(weights, 1);
        return new MarketBots(engine, INSTRUMENTS, weights, new SplittableRandom(seed), trendShare, impactBps);
    }

    private static MatchingEngine engine() {
        return new MatchingEngine(INSTRUMENTS, trade -> { }, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
    }

    @Test
    void newsMovesEveryInstrumentInTheSectorAndOnlyThose() {
        MatchingEngine engine = engine();
        MarketBots bots = bots(engine, 0, 0, 1);
        bots.quoteAll();
        String sector = INSTRUMENTS.getFirst().sector();

        int sent = bots.applyNews(sector, 0.02);

        assertThat(sent).isPositive();
        for (Instrument instrument : INSTRUMENTS) {
            double ratio = bots.fairCents(instrument.symbol()) / instrument.startPriceCents();
            if (instrument.sector().equals(sector)) {
                assertThat(ratio).as(instrument.symbol()).isCloseTo(1.02, org.assertj.core.data.Offset.offset(1e-9));
                // the maker requoted around the new price
                assertThat(engine.drainPrices(true).stream()
                        .filter(p -> p.symbol().equals(instrument.symbol())).findFirst().orElseThrow().bestBidCents())
                        .isGreaterThan(instrument.startPriceCents());
            } else {
                assertThat(ratio).as(instrument.symbol()).isEqualTo(1.0);
            }
        }
    }

    @Test
    void trendFollowersMakeMovesLastLonger() {
        // Same random takers, with and without trend followers and impact: with them, price changes
        // keep their direction more often from one sample to the next (positive autocorrelation)
        assertThat(autocorrelation(0.6, 4)).isGreaterThan(autocorrelation(0, 0) + 0.05);
    }

    @Test
    void priceImpactMovesTheFairPriceWithTakerFlow() {
        MatchingEngine engine = engine();
        MarketBots bots = bots(engine, 1.0, 5, 3);
        bots.quoteAll();
        bots.applyNews(INSTRUMENTS.getFirst().sector(), 0.01); // gives that sector an upward trend

        for (int i = 0; i < 5_000; i++) {
            bots.step();
        }

        long movedAway = INSTRUMENTS.stream()
                .filter(i -> Math.abs(bots.fairCents(i.symbol()) / i.startPriceCents() - 1) > 0.002).count();
        assertThat(movedAway).isGreaterThan(INSTRUMENTS.size() / 2);
    }

    @Test
    void newsDeskPicksASectorAndAMoveWithinTheLimit() {
        List<Object[]> announced = new ArrayList<>();
        EngineProperties.Bots settings = new EngineProperties.Bots(true, 0, 5, 0, 1, 0, 0, Duration.ofSeconds(1), 0.03);
        NewsDesk desk = new NewsDesk((sector, move) -> announced.add(new Object[] {sector, move}), INSTRUMENTS, settings);

        for (int i = 0; i < 50; i++) {
            desk.maybePublish(); // chance 1 per second at a 1 s interval
        }

        assertThat(announced).hasSize(50);
        assertThat(announced).allSatisfy(a -> {
            assertThat(INSTRUMENTS.stream().map(Instrument::sector)).contains((String) a[0]);
            assertThat(Math.abs((double) a[1])).isBetween(0.009, 0.03);
        });
        assertThat(announced.stream().filter(a -> (double) a[1] > 0)).isNotEmpty();
        assertThat(announced.stream().filter(a -> (double) a[1] < 0)).isNotEmpty();
    }

    @Test
    void newsCanBeTurnedOff() {
        List<String> announced = new ArrayList<>();
        EngineProperties.Bots off = new EngineProperties.Bots(true, 0, 5, 0, 1, 0, 0, Duration.ZERO, 0.03);
        NewsDesk desk = new NewsDesk((sector, move) -> announced.add(sector), INSTRUMENTS, off);

        for (int i = 0; i < 100; i++) {
            desk.maybePublish();
        }

        assertThat(announced).isEmpty();
    }

    /** Lag-1 autocorrelation of one instrument's fair-price changes, sampled every 20 steps. */
    private static double autocorrelation(double trendShare, double impactBps) {
        List<Instrument> one = List.of(INSTRUMENTS.getFirst());
        MatchingEngine engine = new MatchingEngine(one, trade -> { }, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        MarketBots bots = new MarketBots(engine, one, new double[] {1}, new SplittableRandom(99), trendShare, impactBps);
        bots.quoteAll();
        List<Double> changes = new ArrayList<>();
        double previous = bots.fairCents(one.getFirst().symbol());
        for (int sample = 0; sample < 3_000; sample++) {
            for (int i = 0; i < 20; i++) {
                bots.step();
            }
            double now = bots.fairCents(one.getFirst().symbol());
            changes.add(Math.log(now / previous));
            previous = now;
        }
        double mean = changes.stream().mapToDouble(Double::doubleValue).average().orElse(0);
        double num = 0;
        double den = 0;
        for (int i = 0; i < changes.size(); i++) {
            double d = changes.get(i) - mean;
            den += d * d;
            if (i > 0) {
                num += d * (changes.get(i - 1) - mean);
            }
        }
        return num / den;
    }
}

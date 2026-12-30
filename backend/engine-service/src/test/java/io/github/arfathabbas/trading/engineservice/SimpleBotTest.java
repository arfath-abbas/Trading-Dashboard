package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.TradeEvent;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class SimpleBotTest {

    private static final List<Instrument> INSTRUMENTS =
            List.of(new Instrument("NOVA", "Nova Robotics plc", "Technology", 10_000));

    private final List<TradeEvent> trades = new ArrayList<>();
    private final MatchingEngine engine =
            new MatchingEngine(INSTRUMENTS, trades::add, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));

    @Test
    void randomOrdersProduceTradesNearTheStartPrice() {
        run(new SimpleBot(engine, INSTRUMENTS, new Random(42)), 500);

        assertThat(trades).isNotEmpty();
        assertThat(trades).allSatisfy(t -> {
            assertThat(t.symbol()).isEqualTo("NOVA");
            assertThat(t.quantity()).isBetween(1L, SimpleBot.MAX_QUANTITY);
            // 500 ticks of at most 0.5% each cannot drift anywhere near zero or double
            assertThat(t.priceCents()).isBetween(5_000L, 20_000L);
        });
    }

    @Test
    void waitingOrdersStayBounded() {
        run(new SimpleBot(engine, INSTRUMENTS, new Random(1)), 5_000);

        assertThat(engine.restingOrderCount("NOVA")).isLessThanOrEqualTo(SimpleBot.MAX_WAITING_ORDERS);
    }

    @Test
    void sameSeedGivesTheSameTrades() {
        assertThat(tradesFor(7)).isEqualTo(tradesFor(7));
    }

    private static List<TradeEvent> tradesFor(long seed) {
        List<TradeEvent> trades = new ArrayList<>();
        MatchingEngine engine = new MatchingEngine(INSTRUMENTS, trades::add, Clock.fixed(Instant.EPOCH, ZoneOffset.UTC));
        run(new SimpleBot(engine, INSTRUMENTS, new Random(seed)), 200);
        return trades;
    }

    private static void run(SimpleBot bot, int ticks) {
        for (int i = 0; i < ticks; i++) {
            bot.tick();
        }
    }
}

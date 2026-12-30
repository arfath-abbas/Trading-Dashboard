package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.TradeEvent;
import java.time.Clock;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.api.Test;

class SimpleBotTest {

    private static final List<Instrument> INSTRUMENTS =
            List.of(new Instrument("NOVA", "Nova Robotics plc", "Technology", 10_000));

    @Test
    void randomOrdersProduceTradesNearTheStartPrice() {
        List<TradeEvent> trades = runBot(42, 500);

        assertThat(trades).isNotEmpty();
        assertThat(trades).allSatisfy(t -> {
            assertThat(t.symbol()).isEqualTo("NOVA");
            assertThat(t.quantity()).isBetween(1L, SimpleBot.MAX_QUANTITY);
            // 500 ticks of at most 0.5% each cannot drift anywhere near zero or double
            assertThat(t.priceCents()).isBetween(5_000L, 20_000L);
        });
    }

    @Test
    void sameSeedGivesTheSameTrades() {
        assertThat(runBot(7, 200)).isEqualTo(runBot(7, 200));
    }

    private static List<TradeEvent> runBot(long seed, int ticks) {
        List<TradeEvent> trades = new ArrayList<>();
        Clock clock = Clock.fixed(java.time.Instant.EPOCH, java.time.ZoneOffset.UTC);
        MatchingEngine engine = new MatchingEngine(INSTRUMENTS, trades::add, clock);
        SimpleBot bot = new SimpleBot(engine, INSTRUMENTS, new Random(seed));
        for (int i = 0; i < ticks; i++) {
            bot.tick();
        }
        return trades;
    }
}

package io.github.arfathabbas.trading.engine;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

/**
 * Feeds the same 20,000 random limit, market and cancel orders to {@link OrderBook} and to the
 * simple {@link ReferenceOrderBook}, and checks they make exactly the same trades and end up in
 * the same state. Catches mistakes the hand-written cases don't think of.
 */
class OrderBookRandomTest {

    private static final int OPERATIONS = 20_000;

    @ParameterizedTest(name = "seed {0}")
    @ValueSource(longs = {1, 2, 3, 42, 2026})
    void matchesTheReferenceBookOnRandomOrders(long seed) {
        Random random = new Random(seed);
        List<Trade> trades = new ArrayList<>();
        OrderBook book = new OrderBook("TEST", trades::add);
        ReferenceOrderBook reference = new ReferenceOrderBook();
        List<Long> placed = new ArrayList<>();
        long nextId = 1;

        for (int i = 0; i < OPERATIONS; i++) {
            int kind = random.nextInt(100);
            if (kind < 55) {
                long id = nextId++;
                Side side = random.nextBoolean() ? Side.BUY : Side.SELL;
                long price = 990 + random.nextInt(21);
                long quantity = 1 + random.nextInt(50);
                assertThat(book.submitLimit(id, side, price, quantity))
                        .isEqualTo(reference.submitLimit(id, side, price, quantity));
                placed.add(id);
            } else if (kind < 65) {
                long id = nextId++;
                Side side = random.nextBoolean() ? Side.BUY : Side.SELL;
                long quantity = 1 + random.nextInt(80);
                assertThat(book.submitMarket(id, side, quantity))
                        .isEqualTo(reference.submitMarket(id, side, quantity));
            } else if (!placed.isEmpty()) {
                long id = placed.get(random.nextInt(placed.size()));
                assertThat(book.cancel(id)).isEqualTo(reference.cancel(id));
            }

            long bid = book.bestBidCents();
            long ask = book.bestAskCents();
            assertThat(bid).isEqualTo(reference.bestBidCents());
            assertThat(ask).isEqualTo(reference.bestAskCents());
            if (bid > 0 && ask > 0) {
                assertThat(bid).as("book must never be left crossed").isLessThan(ask);
            }
        }

        assertThat(trades).isEqualTo(reference.trades());
        assertThat(book.orderCount()).isEqualTo(reference.orderCount());
        assertThat(trades).hasSizeGreaterThan(1_000);
    }
}

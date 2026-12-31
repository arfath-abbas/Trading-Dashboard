package io.github.arfathabbas.trading.contracts;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class OrderMessagesTest {

    private static final Instant NOW = Instant.parse("2026-12-31T10:00:00Z");
    private static final OrderCommand PLACE =
            OrderCommand.place("r1", "a1", "NOVA", OrderSide.BUY, OrderType.LIMIT, 1_000, 5, NOW);

    @Test
    void placeAndCancelCommandsCarryWhatTheEngineNeeds() {
        assertThat(PLACE.action()).isEqualTo(OrderCommand.Action.PLACE);
        assertThat(PLACE.priceCents()).isEqualTo(1_000);

        OrderCommand cancel = OrderCommand.cancel("r1", "a1", "NOVA", NOW);
        assertThat(cancel.action()).isEqualTo(OrderCommand.Action.CANCEL);
        assertThat(cancel.side()).isNull();
        assertThat(cancel.quantity()).isZero();
    }

    @Test
    void orderEventsCarryTheirKindAndOrder() {
        assertThat(OrderEvent.accepted(PLACE, 5, 7, NOW))
                .extracting(OrderEvent::kind, OrderEvent::orderRef, OrderEvent::quantity, OrderEvent::runId)
                .containsExactly(OrderEvent.Kind.ACCEPTED, "r1", 5L, 7L);
        assertThat(OrderEvent.fill("r1", "a1", "NOVA", 990, 2, 7, 11, NOW))
                .extracting(OrderEvent::kind, OrderEvent::priceCents, OrderEvent::tradeId)
                .containsExactly(OrderEvent.Kind.FILL, 990L, 11L);
        assertThat(OrderEvent.cancelled("r1", "a1", "NOVA", 3, "Cancelled by user", 7, NOW))
                .extracting(OrderEvent::kind, OrderEvent::quantity, OrderEvent::reason)
                .containsExactly(OrderEvent.Kind.CANCELLED, 3L, "Cancelled by user");
        assertThat(OrderEvent.rejected(PLACE, "Unknown instrument", 7, NOW))
                .extracting(OrderEvent::kind, OrderEvent::reason)
                .containsExactly(OrderEvent.Kind.REJECTED, "Unknown instrument");

        OrderEvent started = OrderEvent.engineStarted(7, NOW);
        assertThat(started.kind()).isEqualTo(OrderEvent.Kind.ENGINE_STARTED);
        assertThat(started.accountId()).isNull();
    }

    @Test
    void feedBatchesKeepMessagesSmall() {
        BookDepth book = new BookDepth("NOVA", List.of(new BookDepth.Level(990, 5, 1)), List.of(), NOW);
        DepthBatch depth = new DepthBatch(0, 1, true, List.of(book));
        PriceBatch prices = new PriceBatch(0, 1, false,
                List.of(new InstrumentPrice("NOVA", 1_000, 1, 1, 1, 990, 1_010, NOW)));

        assertThat(depth.books()).containsExactly(book);
        assertThat(prices.prices()).hasSize(1);
        assertThat(DepthBatch.MAX_BOOKS * 2 * BookDepth.LEVELS).isLessThan(PriceBatch.MAX_PRICES * 10);
    }
}

package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.OrderCommand;
import io.github.arfathabbas.trading.contracts.OrderEvent;
import io.github.arfathabbas.trading.contracts.OrderEvent.Kind;
import io.github.arfathabbas.trading.contracts.OrderSide;
import io.github.arfathabbas.trading.contracts.OrderType;
import io.github.arfathabbas.trading.engine.Side;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;

class UserOrdersTest {

    private static final Instant NOW = Instant.parse("2026-12-31T10:00:00Z");
    private static final String ALICE = "alice";
    private static final String BOB = "bob";

    private final List<OrderEvent> events = new ArrayList<>();
    private final MatchingEngine engine = new MatchingEngine(
            List.of(new Instrument("NOVA", "Nova Robotics plc", "Technology", 10_000)),
            trade -> { }, Clock.fixed(NOW, ZoneOffset.UTC), 1, 1, 77);
    private final UserOrders users = new UserOrders(engine, events::add);

    private static OrderCommand limit(String ref, String account, OrderSide side, long price, long quantity) {
        return OrderCommand.place(ref, account, "NOVA", side, OrderType.LIMIT, price, quantity, NOW);
    }

    @Test
    void limitOrderThatDoesNotCrossIsAcceptedAndWaits() {
        users.handle(limit("o1", ALICE, OrderSide.BUY, 9_900, 10));

        assertThat(events).extracting(OrderEvent::kind).containsExactly(Kind.ACCEPTED);
        assertThat(events.getFirst().quantity()).isEqualTo(10);
        assertThat(events.getFirst().runId()).isEqualTo(77);
        assertThat(engine.restingOrderCount("NOVA")).isEqualTo(1);
    }

    @Test
    void fillsAreReportedToBothUsersWhenTheyTradeWithEachOther() {
        users.handle(limit("sell", BOB, OrderSide.SELL, 10_000, 10));
        users.handle(limit("buy", ALICE, OrderSide.BUY, 10_100, 4));

        List<OrderEvent> fills = events.stream().filter(e -> e.kind() == Kind.FILL).toList();
        assertThat(fills).extracting(OrderEvent::orderRef).containsExactlyInAnyOrder("buy", "sell");
        assertThat(fills).allSatisfy(f -> {
            assertThat(f.priceCents()).isEqualTo(10_000);
            assertThat(f.quantity()).isEqualTo(4);
            assertThat(f.tradeId()).isEqualTo(1);
            assertThat(f.runId()).isEqualTo(77);
        });
        assertThat(events.get(events.size() - 3).kind()).as("accepted before its fills").isEqualTo(Kind.ACCEPTED);
    }

    @Test
    void waitingUserOrderIsReportedWhenABotTradesAgainstItLater() {
        users.handle(limit("o1", ALICE, OrderSide.SELL, 10_000, 10));

        engine.submitMarket("NOVA", Side.BUY, 6); // a bot

        assertThat(events).last().satisfies(e -> {
            assertThat(e.kind()).isEqualTo(Kind.FILL);
            assertThat(e.orderRef()).isEqualTo("o1");
            assertThat(e.accountId()).isEqualTo(ALICE);
            assertThat(e.quantity()).isEqualTo(6);
        });
    }

    @Test
    void marketOrderFillsWithinItsProtectionPriceAndCancelsTheRest() {
        engine.submitLimit("NOVA", Side.SELL, 10_000, 3);
        engine.submitLimit("NOVA", Side.SELL, 11_000, 50);

        users.handle(OrderCommand.place("m1", ALICE, "NOVA", OrderSide.BUY, OrderType.MARKET, 10_500, 10, NOW));

        assertThat(events).extracting(OrderEvent::kind).containsExactly(Kind.ACCEPTED, Kind.FILL, Kind.CANCELLED);
        assertThat(events.get(1).quantity()).isEqualTo(3);
        assertThat(events.get(2).quantity()).isEqualTo(7);
        assertThat(engine.restingOrderCount("NOVA")).as("market orders never wait").isEqualTo(1);
    }

    @Test
    void cancelRemovesTheRestOfTheOrder() {
        users.handle(limit("o1", ALICE, OrderSide.BUY, 9_900, 10));
        engine.submitMarket("NOVA", Side.SELL, 4);

        users.handle(OrderCommand.cancel("o1", ALICE, "NOVA", NOW));

        assertThat(events).last().satisfies(e -> {
            assertThat(e.kind()).isEqualTo(Kind.CANCELLED);
            assertThat(e.quantity()).isEqualTo(6);
            assertThat(e.reason()).isEqualTo("Cancelled by user");
        });
        assertThat(engine.restingOrderCount("NOVA")).isZero();
        assertThat(users.openOrders()).isZero();
    }

    @Test
    void cancellingAnOrderThatIsNotOpenOrBelongsToSomeoneElseIsRejected() {
        users.handle(limit("o1", ALICE, OrderSide.BUY, 9_900, 10));

        users.handle(OrderCommand.cancel("o1", BOB, "NOVA", NOW));
        users.handle(OrderCommand.cancel("missing", ALICE, "NOVA", NOW));

        assertThat(events.subList(1, 3)).allSatisfy(e -> {
            assertThat(e.kind()).isEqualTo(Kind.REJECTED);
            assertThat(e.reason()).isEqualTo("Order is not open");
        });
        assertThat(engine.restingOrderCount("NOVA")).isEqualTo(1);
    }

    @Test
    void aCommandDeliveredTwiceIsCarriedOutOnce() {
        OrderCommand order = limit("o1", ALICE, OrderSide.BUY, 9_900, 10);

        users.handle(order);
        users.handle(order);

        assertThat(events).hasSize(1);
        assertThat(engine.restingOrderCount("NOVA")).isEqualTo(1);
    }

    @Test
    void invalidOrdersAreRejectedWithAReason() {
        users.handle(OrderCommand.place("a", ALICE, "NOPE", OrderSide.BUY, OrderType.LIMIT, 100, 1, NOW));
        users.handle(limit("b", ALICE, OrderSide.BUY, 100, 0));
        users.handle(limit("c", ALICE, OrderSide.BUY, 0, 1));

        assertThat(events).extracting(OrderEvent::kind).containsOnly(Kind.REJECTED);
        assertThat(events).extracting(OrderEvent::reason)
                .containsExactly("Unknown instrument", "Quantity must be between 1 and 1000000", "Price must be positive");
    }
}

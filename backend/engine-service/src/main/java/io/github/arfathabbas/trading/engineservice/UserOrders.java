package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.OrderCommand;
import io.github.arfathabbas.trading.contracts.OrderEvent;
import io.github.arfathabbas.trading.contracts.OrderSide;
import io.github.arfathabbas.trading.contracts.OrderType;
import io.github.arfathabbas.trading.engine.Side;
import io.github.arfathabbas.trading.engine.Trade;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.function.Consumer;

/**
 * Users' orders in one shard (#37): carries out their commands on the shard's books and reports
 * what happens to each order as {@link OrderEvent}s. Bots' orders are never reported.
 *
 * <p>For a PLACE it reports ACCEPTED first, then any FILLs as they happen (also later, when other
 * orders trade against it), and CANCELLED for whatever will never trade. A market order is carried
 * out as "fill at the protection price or better, cancel the rest" (#38).
 *
 * <p>Commands Kafka delivers twice are ignored (it remembers the last {@link #REMEMBERED_REFS}
 * order refs). Not thread-safe: runs on its shard's thread.
 */
final class UserOrders implements TradeObserver {

    static final int REMEMBERED_REFS = 100_000;
    static final long MAX_QUANTITY = 1_000_000;

    private static final class Open {
        final String ref;
        final String accountId;
        final String symbol;
        final long orderId;
        long remaining;

        Open(String ref, String accountId, String symbol, long orderId, long remaining) {
            this.ref = ref;
            this.accountId = accountId;
            this.symbol = symbol;
            this.orderId = orderId;
            this.remaining = remaining;
        }
    }

    private final MatchingEngine engine;
    private final Consumer<OrderEvent> events;
    private final Map<Long, Open> byOrderId = new HashMap<>();
    private final Map<String, Open> byRef = new HashMap<>();
    private final Map<String, Boolean> seenRefs = new LinkedHashMap<>(16, 0.75f, false) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, Boolean> eldest) {
            return size() > REMEMBERED_REFS;
        }
    };

    UserOrders(MatchingEngine engine, Consumer<OrderEvent> events) {
        this.engine = engine;
        this.events = events;
        engine.observeTrades(this);
    }

    void handle(OrderCommand command) {
        if (command.action() == OrderCommand.Action.CANCEL) {
            cancel(command);
        } else {
            place(command);
        }
    }

    private void place(OrderCommand command) {
        if (command.orderRef() == null || seenRefs.put(command.orderRef(), Boolean.TRUE) != null) {
            return; // delivered twice
        }
        String problem = validate(command);
        if (problem != null) {
            events.accept(OrderEvent.rejected(command, problem, engine.runId(), engine.now()));
            return;
        }

        long orderId = engine.newOrderId();
        Open open = new Open(command.orderRef(), command.accountId(), command.symbol(), orderId, command.quantity());
        byOrderId.put(orderId, open);
        byRef.put(open.ref, open);
        events.accept(OrderEvent.accepted(command, command.quantity(), engine.runId(), engine.now()));

        Side side = command.side() == OrderSide.BUY ? Side.BUY : Side.SELL;
        long resting = engine.submitLimit(orderId, command.symbol(), side, command.priceCents(), command.quantity())
                .leftoverQuantity();
        if (command.type() == OrderType.MARKET && resting > 0) {
            engine.cancel(command.symbol(), orderId);
            forget(open);
            events.accept(OrderEvent.cancelled(open.ref, open.accountId, open.symbol, resting,
                    "Not enough offers within the protection price", engine.runId(), engine.now()));
        }
    }

    private void cancel(OrderCommand command) {
        Open open = command.orderRef() == null ? null : byRef.get(command.orderRef());
        if (open == null || !open.accountId.equals(command.accountId())) {
            events.accept(OrderEvent.rejected(command, "Order is not open", engine.runId(), engine.now()));
            return;
        }
        engine.cancel(open.symbol, open.orderId);
        forget(open);
        events.accept(OrderEvent.cancelled(open.ref, open.accountId, open.symbol, open.remaining,
                "Cancelled by user", engine.runId(), engine.now()));
    }

    @Override
    public void onTrade(String symbol, Trade trade, Instant at) {
        report(trade.buyOrderId(), trade, at);
        report(trade.sellOrderId(), trade, at);
    }

    private void report(long orderId, Trade trade, Instant at) {
        Open open = byOrderId.get(orderId);
        if (open == null) {
            return; // a bot's order
        }
        open.remaining -= trade.quantity();
        events.accept(OrderEvent.fill(open.ref, open.accountId, open.symbol, trade.priceCents(), trade.quantity(),
                engine.runId(), trade.tradeId(), at));
        if (open.remaining <= 0) {
            forget(open);
        }
    }

    int openOrders() {
        return byRef.size();
    }

    private void forget(Open open) {
        byOrderId.remove(open.orderId);
        byRef.remove(open.ref);
    }

    private String validate(OrderCommand command) {
        if (command.symbol() == null || !engine.trades(command.symbol())) {
            return "Unknown instrument";
        }
        if (command.side() == null || command.type() == null || command.accountId() == null) {
            return "Incomplete order";
        }
        if (command.quantity() <= 0 || command.quantity() > MAX_QUANTITY) {
            return "Quantity must be between 1 and " + MAX_QUANTITY;
        }
        if (command.priceCents() <= 0) {
            return "Price must be positive";
        }
        return null;
    }
}

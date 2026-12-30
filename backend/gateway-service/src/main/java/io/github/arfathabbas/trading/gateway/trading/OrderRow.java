package io.github.arfathabbas.trading.gateway.trading;

import io.github.arfathabbas.trading.contracts.OrderSide;
import io.github.arfathabbas.trading.contracts.OrderType;
import io.github.arfathabbas.trading.gateway.trading.TradingViews.OrderView;
import java.time.Instant;
import java.util.UUID;

/** One row of the {@code orders} table. */
record OrderRow(
        UUID ref,
        UUID accountId,
        String symbol,
        OrderSide side,
        OrderType type,
        long priceCents,
        long quantity,
        long filledQuantity,
        long filledCostCents,
        long reservedCashCents,
        String status,
        String reason,
        Long runId,
        Instant createdAt,
        Instant updatedAt) {

    static final String PENDING = "PENDING";
    static final String OPEN = "OPEN";
    static final String FILLED = "FILLED";
    static final String CANCELLED = "CANCELLED";
    static final String REJECTED = "REJECTED";

    boolean isFinal() {
        return !PENDING.equals(status) && !OPEN.equals(status);
    }

    long unfilledQuantity() {
        return quantity - filledQuantity;
    }

    OrderView toView() {
        long average = filledQuantity == 0 ? 0 : Math.round((double) filledCostCents / filledQuantity);
        return new OrderView(ref.toString(), symbol, side, type, priceCents, quantity, filledQuantity, average,
                status, reason, createdAt, updatedAt);
    }
}

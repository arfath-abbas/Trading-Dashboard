package io.github.arfathabbas.trading.contracts;

import java.time.Instant;

/**
 * What happened to a user's order, sent by the engine on {@link Topics#ORDER_EVENTS} (#37), keyed by
 * account so one user's events stay in order.
 *
 * <ul>
 *   <li>{@code ACCEPTED}: the engine took the order (sent before any of its fills); {@code quantity}
 *       is the order's size and {@code runId} the engine run whose book now holds it.</li>
 *   <li>{@code FILL}: part or all of it traded: {@code quantity} shares at {@code priceCents}.
 *       {@code (runId, tradeId)} identify the trade, so a fill delivered twice counts once.</li>
 *   <li>{@code CANCELLED}: {@code quantity} shares will never trade (user cancel, or the unfilled
 *       part of a market order).</li>
 *   <li>{@code REJECTED}: the engine refused the command; see {@code reason}.</li>
 *   <li>{@code ENGINE_STARTED}: a new engine run began (no order fields). Orders waiting in the
 *       previous run's books are gone (#19).</li>
 * </ul>
 */
public record OrderEvent(
        Kind kind,
        String orderRef,
        String accountId,
        String symbol,
        long priceCents,
        long quantity,
        long runId,
        long tradeId,
        String reason,
        Instant at) {

    public enum Kind { ACCEPTED, FILL, CANCELLED, REJECTED, ENGINE_STARTED }

    public static OrderEvent accepted(OrderCommand order, long quantity, long runId, Instant at) {
        return new OrderEvent(Kind.ACCEPTED, order.orderRef(), order.accountId(), order.symbol(),
                order.priceCents(), quantity, runId, 0, null, at);
    }

    public static OrderEvent fill(String orderRef, String accountId, String symbol, long priceCents, long quantity,
            long runId, long tradeId, Instant at) {
        return new OrderEvent(Kind.FILL, orderRef, accountId, symbol, priceCents, quantity, runId, tradeId, null, at);
    }

    public static OrderEvent cancelled(String orderRef, String accountId, String symbol, long quantity,
            String reason, long runId, Instant at) {
        return new OrderEvent(Kind.CANCELLED, orderRef, accountId, symbol, 0, quantity, runId, 0, reason, at);
    }

    public static OrderEvent rejected(OrderCommand command, String reason, long runId, Instant at) {
        return new OrderEvent(Kind.REJECTED, command.orderRef(), command.accountId(), command.symbol(),
                0, 0, runId, 0, reason, at);
    }

    public static OrderEvent engineStarted(long runId, Instant at) {
        return new OrderEvent(Kind.ENGINE_STARTED, null, null, null, 0, 0, runId, 0, null, at);
    }
}

package io.github.arfathabbas.trading.contracts;

import java.time.Instant;

/**
 * A user's instruction to the engine, sent by the gateway on {@link Topics#ORDERS} (#37), keyed by
 * symbol so commands for one instrument reach its engine shard in order.
 *
 * <p>A {@code MARKET} order carries a protection price: the engine fills it at that price or
 * better and cancels the rest straight away, so a market buy can never cost more than the cash the
 * gateway set aside for it (#38).
 *
 * @param action      {@link Action#PLACE} a new order or {@link Action#CANCEL} an existing one
 * @param orderRef    the order's id, chosen by the browser (a UUID); a CANCEL names the order to cancel
 * @param accountId   whose order it is
 * @param symbol      instrument code
 * @param side        BUY or SELL (PLACE only)
 * @param type        LIMIT or MARKET (PLACE only)
 * @param priceCents  limit price, or the protection price of a market order (PLACE only)
 * @param quantity    shares (PLACE only)
 * @param sentAt      when the gateway sent it
 */
public record OrderCommand(
        Action action,
        String orderRef,
        String accountId,
        String symbol,
        OrderSide side,
        OrderType type,
        long priceCents,
        long quantity,
        Instant sentAt) {

    public enum Action { PLACE, CANCEL }

    public static OrderCommand place(String orderRef, String accountId, String symbol, OrderSide side,
            OrderType type, long priceCents, long quantity, Instant sentAt) {
        return new OrderCommand(Action.PLACE, orderRef, accountId, symbol, side, type, priceCents, quantity, sentAt);
    }

    public static OrderCommand cancel(String orderRef, String accountId, String symbol, Instant sentAt) {
        return new OrderCommand(Action.CANCEL, orderRef, accountId, symbol, null, null, 0, 0, sentAt);
    }
}

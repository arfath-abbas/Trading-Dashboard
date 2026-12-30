package io.github.arfathabbas.trading.gateway.trading;

import io.github.arfathabbas.trading.contracts.OrderSide;
import io.github.arfathabbas.trading.contracts.OrderType;
import java.time.Instant;
import java.util.List;

/** What the trading API and the WebSocket send to the browser. Money is in cents. */
public final class TradingViews {

    private TradingViews() {
    }

    /** A new guest session. */
    public record SessionView(String token, String accountId, Instant expiresAt) {
    }

    /**
     * A guest's money and shares. Available cash = cash − reserved (set aside for open buy orders);
     * available shares = quantity − reserved (set aside for open sell orders).
     */
    public record AccountView(String accountId, Instant expiresAt, long cashCents, long reservedCashCents,
            List<PositionView> positions) {
    }

    /** Shares of one instrument; {@code costCents} is what the shares held cost in total. */
    public record PositionView(String symbol, long quantity, long reservedQuantity, long costCents) {
    }

    /**
     * One of the guest's orders.
     *
     * @param priceCents             limit price, or a market order's protection price
     * @param averageFillPriceCents  average price of the shares filled so far (0 if none)
     * @param status                 PENDING, OPEN, FILLED, CANCELLED or REJECTED
     */
    public record OrderView(String orderRef, String symbol, OrderSide side, OrderType type, long priceCents,
            long quantity, long filledQuantity, long averageFillPriceCents, String status, String reason,
            Instant createdAt, Instant updatedAt) {
    }
}

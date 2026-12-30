package io.github.arfathabbas.trading.contracts;

import java.time.Instant;
import java.util.Objects;

/**
 * One trade made by the engine, published to the {@link Topics#TRADES} Kafka topic as JSON.
 *
 * <p>Prices are whole cents ({@code long}) so no floating-point rounding can creep in.
 *
 * @param symbol      instrument code, also the Kafka message key (keeps one symbol's trades in order)
 * @param tradeId     sequence number of the trade within its symbol, starting at 1
 * @param priceCents  price per share in cents
 * @param quantity    number of shares traded
 * @param executedAt  when the engine matched the orders
 */
public record TradeEvent(String symbol, long tradeId, long priceCents, long quantity, Instant executedAt) {

    public TradeEvent {
        Objects.requireNonNull(symbol, "symbol");
        Objects.requireNonNull(executedAt, "executedAt");
        if (priceCents <= 0) {
            throw new IllegalArgumentException("priceCents must be positive: " + priceCents);
        }
        if (quantity <= 0) {
            throw new IllegalArgumentException("quantity must be positive: " + quantity);
        }
    }
}

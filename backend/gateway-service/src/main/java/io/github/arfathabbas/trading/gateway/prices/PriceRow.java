package io.github.arfathabbas.trading.gateway.prices;

import io.github.arfathabbas.trading.contracts.TradeEvent;
import java.time.Instant;

/**
 * Latest market data for one instrument: one row of the market watch table.
 *
 * @param symbol          instrument code
 * @param lastPriceCents  price of the latest trade, in cents
 * @param lastQuantity    shares in the latest trade
 * @param volume          total shares traded since the gateway started counting
 * @param updatedAt       time of the latest trade
 */
public record PriceRow(String symbol, long lastPriceCents, long lastQuantity, long volume, Instant updatedAt) {

    static PriceRow first(TradeEvent trade) {
        return new PriceRow(trade.symbol(), trade.priceCents(), trade.quantity(), trade.quantity(), trade.executedAt());
    }

    PriceRow after(TradeEvent trade) {
        return new PriceRow(symbol, trade.priceCents(), trade.quantity(), volume + trade.quantity(), trade.executedAt());
    }
}

package io.github.arfathabbas.trading.contracts;

import java.time.Instant;

/**
 * Latest market data for one instrument: one row of the market watch.
 *
 * <p>Counts (volume, trade count) are since the engine run started. Before the first trade the
 * last price is the instrument's start price, with volume 0. A best price of 0 means no offers on
 * that side.
 *
 * @param symbol          instrument code
 * @param lastPriceCents  price of the latest trade, in cents
 * @param lastQuantity    shares in the latest trade
 * @param volume          total shares traded this run
 * @param tradeCount      number of trades this run
 * @param bestBidCents    highest price someone is waiting to buy at
 * @param bestAskCents    lowest price someone is waiting to sell at
 * @param asOf            when the engine took this snapshot
 */
public record InstrumentPrice(
        String symbol,
        long lastPriceCents,
        long lastQuantity,
        long volume,
        long tradeCount,
        long bestBidCents,
        long bestAskCents,
        Instant asOf) {
}

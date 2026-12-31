package io.github.arfathabbas.trading.contracts;

import java.time.Instant;
import java.util.List;

/**
 * The top of one instrument's order book (#40): the best {@link #LEVELS} prices on each side.
 *
 * @param symbol  instrument code
 * @param bids    buy prices, highest first
 * @param asks    sell prices, lowest first
 * @param asOf    when the engine took this snapshot
 */
public record BookDepth(String symbol, List<Level> bids, List<Level> asks, Instant asOf) {

    /** Prices per side in each snapshot. */
    public static final int LEVELS = 5;

    /**
     * @param priceCents  price
     * @param quantity    total shares waiting at it
     * @param orders      how many orders make up that quantity
     */
    public record Level(long priceCents, long quantity, int orders) {
    }
}

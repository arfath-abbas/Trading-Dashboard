package io.github.arfathabbas.trading.engine;

/**
 * One price in the order book: everything waiting at that price on one side.
 *
 * @param priceCents  the price
 * @param quantity    total shares waiting at it
 * @param orders      how many orders make up that quantity
 */
public record DepthLevel(long priceCents, long quantity, int orders) {
}

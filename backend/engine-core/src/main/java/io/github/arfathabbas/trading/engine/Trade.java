package io.github.arfathabbas.trading.engine;

/**
 * A match between a buy order and a sell order.
 *
 * @param tradeId      sequence number within the book, starting at 1
 * @param buyOrderId   the buying order
 * @param sellOrderId  the selling order
 * @param priceCents   the price of the order that was already waiting in the book
 * @param quantity     shares traded
 */
public record Trade(long tradeId, long buyOrderId, long sellOrderId, long priceCents, long quantity) {
}

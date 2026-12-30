package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.TradeEvent;
import java.util.List;

/**
 * What happened to a submitted order.
 *
 * @param orderId           id the engine gave the order (use it to cancel)
 * @param trades            trades it made, in order
 * @param leftoverQuantity  for a limit order, shares left waiting in the book; for a market order,
 *                          shares that could not be filled and were cancelled
 */
public record OrderResult(long orderId, List<TradeEvent> trades, long leftoverQuantity) {
}

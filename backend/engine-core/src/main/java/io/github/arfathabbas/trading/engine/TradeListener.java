package io.github.arfathabbas.trading.engine;

/** Receives each trade as the book makes it, in order. Called on the thread that submitted the order. */
@FunctionalInterface
public interface TradeListener {

    void onTrade(Trade trade);
}

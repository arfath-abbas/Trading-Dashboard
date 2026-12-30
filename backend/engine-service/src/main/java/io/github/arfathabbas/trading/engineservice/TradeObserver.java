package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.engine.Trade;
import java.time.Instant;

/** Sees every trade with the ids of both orders involved, on the shard's thread. */
@FunctionalInterface
interface TradeObserver {

    TradeObserver NONE = (symbol, trade, at) -> { };

    void onTrade(String symbol, Trade trade, Instant at);
}

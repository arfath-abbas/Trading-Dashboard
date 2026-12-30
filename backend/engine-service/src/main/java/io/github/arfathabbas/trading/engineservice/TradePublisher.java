package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.TradeEvent;

/** Sends trades out of the engine. Kafka in production; a simple list in unit tests. */
public interface TradePublisher {

    void publish(TradeEvent trade);
}

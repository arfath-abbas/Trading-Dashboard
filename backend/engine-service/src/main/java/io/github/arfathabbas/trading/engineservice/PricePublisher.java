package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.PriceBatch;

/** Sends conflated price batches out of the engine. Kafka in production; a simple list in unit tests. */
public interface PricePublisher {

    void publish(PriceBatch batch);
}

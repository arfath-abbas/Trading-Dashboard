package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.DepthBatch;

/** Sends order book snapshots out of the engine. Kafka in production; a list in unit tests. */
public interface DepthPublisher {

    void publish(DepthBatch batch);
}

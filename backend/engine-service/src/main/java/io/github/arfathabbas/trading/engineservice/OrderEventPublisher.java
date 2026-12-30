package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.OrderEvent;

/** Sends what happened to users' orders out of the engine. Kafka in production; a list in unit tests. */
public interface OrderEventPublisher {

    void publish(OrderEvent event);
}

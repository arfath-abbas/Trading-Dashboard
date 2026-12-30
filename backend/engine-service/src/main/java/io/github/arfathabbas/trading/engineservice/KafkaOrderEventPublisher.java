package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.OrderEvent;
import io.github.arfathabbas.trading.contracts.Topics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Publishes order events to {@link Topics#ORDER_EVENTS}, keyed by account so each user's events
 * stay in order ({@code engine} for engine-wide events).
 */
public class KafkaOrderEventPublisher implements OrderEventPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaOrderEventPublisher.class);

    private final KafkaTemplate<String, OrderEvent> kafka;

    public KafkaOrderEventPublisher(KafkaTemplate<String, OrderEvent> kafka) {
        this.kafka = kafka;
    }

    @Override
    public void publish(OrderEvent event) {
        String key = event.accountId() != null ? event.accountId() : "engine";
        kafka.send(Topics.ORDER_EVENTS, key, event).whenComplete((result, error) -> {
            if (error != null) {
                log.warn("Could not publish {} for order {}", event.kind(), event.orderRef(), error);
            }
        });
    }
}

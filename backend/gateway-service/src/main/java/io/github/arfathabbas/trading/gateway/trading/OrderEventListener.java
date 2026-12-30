package io.github.arfathabbas.trading.gateway.trading;

import io.github.arfathabbas.trading.contracts.OrderEvent;
import io.github.arfathabbas.trading.contracts.Topics;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Applies what the engine reports about users' orders (#37), then pushes the changed orders and
 * balances to those users' browsers. Starts from the oldest unread event, so nothing is missed
 * while the gateway is down. Unreadable messages are logged and skipped.
 */
public class OrderEventListener {

    private static final Logger log = LoggerFactory.getLogger(OrderEventListener.class);

    private final TradingService trading;
    private final UserUpdates updates;
    private final JsonMapper json;

    public OrderEventListener(TradingService trading, UserUpdates updates, JsonMapper json) {
        this.trading = trading;
        this.updates = updates;
        this.json = json;
    }

    @KafkaListener(topics = Topics.ORDER_EVENTS, groupId = "${gateway.kafka.order-events-group-id}",
            properties = "auto.offset.reset=earliest")
    public void onEvents(List<ConsumerRecord<String, String>> records) {
        Set<UUID> changed = new LinkedHashSet<>();
        for (ConsumerRecord<String, String> record : records) {
            OrderEvent event;
            try {
                event = json.readValue(record.value(), OrderEvent.class);
            } catch (JacksonException e) {
                log.warn("Skipping unreadable order event at {}-{}@{}: {}",
                        record.topic(), record.partition(), record.offset(), e.getMessage());
                continue;
            }
            if (event.kind() == null) {
                continue;
            }
            changed.addAll(trading.apply(event));
        }
        changed.forEach(updates::accountChanged);
    }
}

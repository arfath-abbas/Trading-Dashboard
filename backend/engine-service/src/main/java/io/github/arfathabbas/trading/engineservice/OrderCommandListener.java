package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.OrderCommand;
import io.github.arfathabbas.trading.contracts.Topics;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads users' commands from {@link Topics#ORDERS} and hands each to the shard that owns its
 * instrument (#37). Starts from the oldest unread command, so orders sent while the engine was
 * down are carried out when it comes back. Unreadable messages are logged and skipped.
 */
public class OrderCommandListener {

    private static final Logger log = LoggerFactory.getLogger(OrderCommandListener.class);

    private final ShardedEngine engine;
    private final JsonMapper json;

    public OrderCommandListener(ShardedEngine engine, JsonMapper json) {
        this.engine = engine;
        this.json = json;
    }

    @KafkaListener(topics = Topics.ORDERS, groupId = "${engine.kafka.orders-group-id}",
            properties = "auto.offset.reset=earliest")
    public void onCommands(List<ConsumerRecord<String, String>> records) {
        for (ConsumerRecord<String, String> record : records) {
            try {
                engine.submit(json.readValue(record.value(), OrderCommand.class));
            } catch (JacksonException | NullPointerException e) {
                log.warn("Skipping unreadable order command at {}-{}@{}: {}",
                        record.topic(), record.partition(), record.offset(), e.getMessage());
            }
        }
    }
}

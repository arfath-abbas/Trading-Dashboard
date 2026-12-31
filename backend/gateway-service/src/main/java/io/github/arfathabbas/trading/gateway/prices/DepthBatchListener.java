package io.github.arfathabbas.trading.gateway.prices;

import io.github.arfathabbas.trading.contracts.DepthBatch;
import io.github.arfathabbas.trading.contracts.Topics;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Feeds the engine's order book snapshots (#40) into the {@link DepthBoard}. Reads only new
 * batches; the engine's full refreshes fill in books that haven't changed. Unreadable messages are
 * logged and skipped.
 */
public class DepthBatchListener {

    private static final Logger log = LoggerFactory.getLogger(DepthBatchListener.class);

    private final DepthBoard board;
    private final JsonMapper json;

    public DepthBatchListener(DepthBoard board, JsonMapper json) {
        this.board = board;
        this.json = json;
    }

    @KafkaListener(topics = Topics.DEPTH, groupId = "${gateway.kafka.depth-group-id}",
            properties = "auto.offset.reset=latest")
    public void onBatches(List<ConsumerRecord<String, String>> records) {
        for (ConsumerRecord<String, String> record : records) {
            try {
                json.readValue(record.value(), DepthBatch.class).books().forEach(board::apply);
            } catch (JacksonException | NullPointerException e) {
                log.warn("Skipping unreadable depth batch at {}-{}@{}: {}",
                        record.topic(), record.partition(), record.offset(), e.getMessage());
            }
        }
    }
}

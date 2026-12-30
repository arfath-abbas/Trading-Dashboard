package io.github.arfathabbas.trading.gateway.prices;

import io.github.arfathabbas.trading.contracts.PriceBatch;
import io.github.arfathabbas.trading.contracts.Topics;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Feeds the engine's conflated price batches (#34) into the {@link PriceBoard}. Reads only new
 * batches ({@code latest}): older ones are out of date, and Redis plus the engine's full refreshes
 * fill in the rest. A message that isn't a valid batch is logged and skipped.
 */
public class PriceBatchListener {

    private static final Logger log = LoggerFactory.getLogger(PriceBatchListener.class);

    private final PriceBoard board;
    private final JsonMapper json;

    public PriceBatchListener(PriceBoard board, JsonMapper json) {
        this.board = board;
        this.json = json;
    }

    @KafkaListener(topics = Topics.PRICES, groupId = "${gateway.kafka.prices-group-id}",
            properties = "auto.offset.reset=latest")
    public void onBatches(List<ConsumerRecord<String, String>> records) {
        for (ConsumerRecord<String, String> record : records) {
            try {
                json.readValue(record.value(), PriceBatch.class).prices().forEach(board::apply);
            } catch (JacksonException | NullPointerException e) {
                log.warn("Skipping unreadable price batch at {}-{}@{}: {}",
                        record.topic(), record.partition(), record.offset(), e.getMessage());
            }
        }
    }
}

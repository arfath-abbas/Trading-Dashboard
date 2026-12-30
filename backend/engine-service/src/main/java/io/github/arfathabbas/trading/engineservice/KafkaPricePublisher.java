package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.PriceBatch;
import io.github.arfathabbas.trading.contracts.Topics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Publishes price batches to {@link Topics#PRICES}, keyed by shard so each shard's batches stay in
 * order. A lost batch is not retried: the next one (or the next full refresh) brings the rows up to date.
 */
public class KafkaPricePublisher implements PricePublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaPricePublisher.class);

    private final KafkaTemplate<String, PriceBatch> kafka;

    public KafkaPricePublisher(KafkaTemplate<String, PriceBatch> kafka) {
        this.kafka = kafka;
    }

    @Override
    public void publish(PriceBatch batch) {
        kafka.send(Topics.PRICES, "shard-" + batch.shard(), batch).whenComplete((result, error) -> {
            if (error != null) {
                log.warn("Could not publish price batch {} of shard {}", batch.sequence(), batch.shard(), error);
            }
        });
    }
}

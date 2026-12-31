package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.DepthBatch;
import io.github.arfathabbas.trading.contracts.Topics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Publishes order book snapshots to {@link Topics#DEPTH}, keyed by shard. A lost batch is not
 * retried: the next one (or the next full refresh) brings the books up to date.
 */
public class KafkaDepthPublisher implements DepthPublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaDepthPublisher.class);

    private final KafkaTemplate<String, DepthBatch> kafka;

    public KafkaDepthPublisher(KafkaTemplate<String, DepthBatch> kafka) {
        this.kafka = kafka;
    }

    @Override
    public void publish(DepthBatch batch) {
        kafka.send(Topics.DEPTH, "shard-" + batch.shard(), batch).whenComplete((result, error) -> {
            if (error != null) {
                log.warn("Could not publish depth batch {} of shard {}", batch.sequence(), batch.shard(), error);
            }
        });
    }
}

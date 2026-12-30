package io.github.arfathabbas.trading.gateway.history;

import io.github.arfathabbas.trading.contracts.TradeEvent;
import io.github.arfathabbas.trading.contracts.Topics;
import java.time.Clock;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.annotation.KafkaListener;
import org.springframework.scheduling.annotation.Scheduled;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Reads every trade from Kafka in batches (#34) and saves them with their candles to Postgres.
 * Starts from the oldest trade Kafka still has ({@code earliest}) the first time, so trades made
 * before the gateway started are kept too. Also deletes history older than the retention window.
 *
 * <p>If saving fails (e.g. Postgres is down) the batch is retried, then skipped; see the error
 * handler in {@code GatewayConfig}.
 */
public class TradeHistoryWriter {

    private static final Logger log = LoggerFactory.getLogger(TradeHistoryWriter.class);

    private final TradeHistoryRepository repository;
    private final JsonMapper json;
    private final Clock clock;
    private final Duration tradesRetention;
    private final Duration candlesRetention;

    public TradeHistoryWriter(TradeHistoryRepository repository, JsonMapper json, Clock clock,
            Duration tradesRetention, Duration candlesRetention) {
        this.repository = repository;
        this.json = json;
        this.clock = clock;
        this.tradesRetention = tradesRetention;
        this.candlesRetention = candlesRetention;
    }

    /**
     * Runs {@code gateway.history.writers} consumers in parallel (at most one per Kafka partition).
     * Each partition carries its own symbols, so writers never update the same candle.
     */
    @KafkaListener(topics = Topics.TRADES, groupId = "${gateway.kafka.history-group-id}",
            concurrency = "${gateway.history.writers}", properties = "auto.offset.reset=earliest")
    public void onTrades(List<ConsumerRecord<String, String>> records) {
        List<TradeEvent> trades = new ArrayList<>(records.size());
        for (ConsumerRecord<String, String> record : records) {
            try {
                trades.add(json.readValue(record.value(), TradeEvent.class));
            } catch (JacksonException | IllegalArgumentException | NullPointerException e) {
                log.warn("Skipping unreadable trade at {}-{}@{}: {}",
                        record.topic(), record.partition(), record.offset(), e.getMessage());
            }
        }
        repository.save(trades);
    }

    @Scheduled(fixedDelayString = "${gateway.history.cleanup-interval}", initialDelayString = "${gateway.history.cleanup-interval}")
    public void deleteOldHistory() {
        int[] deleted = repository.deleteOlderThan(
                clock.instant().minus(tradesRetention), clock.instant().minus(candlesRetention));
        if (deleted[0] > 0 || deleted[1] > 0) {
            log.info("Deleted {} old trades and {} old candles", deleted[0], deleted[1]);
        }
    }
}

package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.contracts.PriceBatch;
import io.github.arfathabbas.trading.contracts.TradeEvent;
import io.github.arfathabbas.trading.contracts.Topics;
import java.time.Clock;
import java.time.Duration;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
@EnableScheduling
class EngineConfig {

    private static final long MB = 1024 * 1024;

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * Every trade, for the history writer. A live feed, not the history (Postgres keeps that), so
     * Kafka keeps at most 1 hour or 256 MB per partition. Without this, stress mode writes ~2 GB a
     * minute and Kafka's 7-day default would fill the shared server's disk. Small segments let old
     * data be deleted in small steps (Kafka only deletes whole segment files).
     */
    @Bean
    NewTopic tradesTopic() {
        return TopicBuilder.name(Topics.TRADES)
                .partitions(3)
                .replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(Duration.ofHours(1).toMillis()))
                .config(TopicConfig.RETENTION_BYTES_CONFIG, String.valueOf(256 * MB))
                .config(TopicConfig.SEGMENT_BYTES_CONFIG, String.valueOf(64 * MB))
                .build();
    }

    /** Conflated prices: only the latest matter, so keep just 10 minutes. */
    @Bean
    NewTopic pricesTopic() {
        return TopicBuilder.name(Topics.PRICES)
                .partitions(3)
                .replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(Duration.ofMinutes(10).toMillis()))
                .config(TopicConfig.RETENTION_BYTES_CONFIG, String.valueOf(64 * MB))
                .config(TopicConfig.SEGMENT_BYTES_CONFIG, String.valueOf(16 * MB))
                .build();
    }

    @Bean
    TradePublisher tradePublisher(KafkaTemplate<String, TradeEvent> kafka) {
        return new KafkaTradePublisher(kafka);
    }

    @Bean
    PricePublisher pricePublisher(KafkaTemplate<String, PriceBatch> kafka) {
        return new KafkaPricePublisher(kafka);
    }

    @Bean
    ShardedEngine shardedEngine(EngineProperties properties, TradePublisher trades, PricePublisher prices, Clock clock) {
        return new ShardedEngine(Instruments.all(), properties, trades, prices, clock);
    }

    @Bean
    EngineStats engineStats(ShardedEngine engine) {
        return new EngineStats(engine);
    }
}

package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instruments;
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

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    /**
     * The trades topic is a live feed, not the history (Postgres keeps that, milestone 4), so Kafka
     * keeps at most 1 hour or 256 MB per partition. Without this, stress mode writes ~2 GB a minute
     * and Kafka's 7-day default would fill the shared server's disk. Small segments let old data be
     * deleted in small steps (Kafka only deletes whole segment files).
     */
    @Bean
    NewTopic tradesTopic() {
        return TopicBuilder.name(Topics.TRADES)
                .partitions(3)
                .replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(Duration.ofHours(1).toMillis()))
                .config(TopicConfig.RETENTION_BYTES_CONFIG, String.valueOf(256L * 1024 * 1024))
                .config(TopicConfig.SEGMENT_BYTES_CONFIG, String.valueOf(64L * 1024 * 1024))
                .build();
    }

    @Bean
    TradePublisher tradePublisher(KafkaTemplate<String, TradeEvent> kafka) {
        return new KafkaTradePublisher(kafka);
    }

    @Bean
    ShardedEngine shardedEngine(EngineProperties properties, TradePublisher publisher, Clock clock) {
        return new ShardedEngine(Instruments.all(), properties, publisher, clock);
    }

    @Bean
    EngineStats engineStats(ShardedEngine engine) {
        return new EngineStats(engine);
    }
}

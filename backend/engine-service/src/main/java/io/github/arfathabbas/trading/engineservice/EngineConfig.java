package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.DepthBatch;
import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.contracts.OrderEvent;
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
import tools.jackson.databind.json.JsonMapper;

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
        return topic(Topics.TRADES, Duration.ofHours(1), 256 * MB, 64 * MB);
    }

    /** Conflated prices: only the latest matter, so keep just 10 minutes. */
    @Bean
    NewTopic pricesTopic() {
        return topic(Topics.PRICES, Duration.ofMinutes(10), 64 * MB, 16 * MB);
    }

    /** Order book tops: only the latest matter, so keep just 10 minutes. */
    @Bean
    NewTopic depthTopic() {
        return topic(Topics.DEPTH, Duration.ofMinutes(10), 64 * MB, 16 * MB);
    }

    /** Users' commands: small, and kept a day so orders sent while the engine is down still arrive. */
    @Bean
    NewTopic ordersTopic() {
        return topic(Topics.ORDERS, Duration.ofDays(1), 64 * MB, 16 * MB);
    }

    /** What happened to users' orders; kept a day so a gateway that was down can catch up. */
    @Bean
    NewTopic orderEventsTopic() {
        return topic(Topics.ORDER_EVENTS, Duration.ofDays(1), 64 * MB, 16 * MB);
    }

    private static NewTopic topic(String name, Duration retention, long retentionBytes, long segmentBytes) {
        return TopicBuilder.name(name)
                .partitions(3)
                .replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(retention.toMillis()))
                .config(TopicConfig.RETENTION_BYTES_CONFIG, String.valueOf(retentionBytes))
                .config(TopicConfig.SEGMENT_BYTES_CONFIG, String.valueOf(segmentBytes))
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
    OrderEventPublisher orderEventPublisher(KafkaTemplate<String, OrderEvent> kafka) {
        return new KafkaOrderEventPublisher(kafka);
    }

    @Bean
    DepthPublisher depthPublisher(KafkaTemplate<String, DepthBatch> kafka) {
        return new KafkaDepthPublisher(kafka);
    }

    @Bean
    ShardedEngine shardedEngine(EngineProperties properties, TradePublisher trades, PricePublisher prices,
            DepthPublisher depth, OrderEventPublisher orderEvents, Clock clock) {
        return new ShardedEngine(Instruments.all(), properties,
                new EnginePublishers(trades, prices, depth, orderEvents), clock);
    }

    @Bean
    NewsDesk newsDesk(ShardedEngine engine, EngineProperties properties) {
        return new NewsDesk(engine::announce, Instruments.all(), properties.bots());
    }

    @Bean
    OrderCommandListener orderCommandListener(ShardedEngine engine, JsonMapper json) {
        return new OrderCommandListener(engine, json);
    }

    @Bean
    EngineStats engineStats(ShardedEngine engine) {
        return new EngineStats(engine);
    }
}

package io.github.arfathabbas.trading.engineservice;

import org.springframework.boot.test.context.TestConfiguration;
import org.springframework.boot.testcontainers.service.connection.ServiceConnection;
import org.springframework.context.annotation.Bean;
import org.testcontainers.kafka.KafkaContainer;

/**
 * Real Kafka for integration tests. Declared as a bean so Spring starts it before the app and
 * stops it after the app has closed its Kafka producer (a static {@code @Container} would stop
 * first and leave the producer retrying at shutdown).
 */
@TestConfiguration(proxyBeanMethods = false)
public class TestContainersConfig {

    @Bean
    @ServiceConnection
    KafkaContainer kafkaContainer() {
        return new KafkaContainer("apache/kafka:4.4.0");
    }
}

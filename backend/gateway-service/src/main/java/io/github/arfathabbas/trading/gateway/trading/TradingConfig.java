package io.github.arfathabbas.trading.gateway.trading;

import io.github.arfathabbas.trading.contracts.Topics;
import io.github.arfathabbas.trading.gateway.GatewayProperties;
import io.github.arfathabbas.trading.gateway.prices.PriceBoard;
import io.github.arfathabbas.trading.gateway.security.GuestRateLimiter;
import io.github.arfathabbas.trading.gateway.security.GuestTokens;
import io.github.arfathabbas.trading.gateway.stream.PriceStreamHandler;
import java.time.Clock;
import java.time.Duration;
import org.apache.kafka.clients.admin.NewTopic;
import org.apache.kafka.common.config.TopicConfig;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.security.oauth2.jwt.JwtDecoder;
import org.springframework.security.oauth2.jwt.JwtEncoder;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
class TradingConfig {

    @Bean
    AccountRepository accountRepository(JdbcTemplate jdbc) {
        return new AccountRepository(jdbc);
    }

    @Bean
    OrderRepository orderRepository(JdbcTemplate jdbc) {
        return new OrderRepository(jdbc);
    }

    @Bean
    TradingService tradingService(AccountRepository accounts, OrderRepository orders, TransactionTemplate transaction,
            KafkaTemplate<String, String> kafka, JsonMapper json, PriceBoard prices, Clock clock,
            GatewayProperties properties) {
        return new TradingService(accounts, orders, transaction, kafka, json, prices, clock, properties.guests());
    }

    @Bean
    GuestTokens guestTokens(JwtEncoder encoder, JwtDecoder decoder) {
        return new GuestTokens(encoder, decoder);
    }

    @Bean
    GuestRateLimiter guestRateLimiter(GatewayProperties properties, Clock clock) {
        return new GuestRateLimiter(properties.guests().perAddressPerHour(), clock);
    }

    @Bean
    UserUpdates userUpdates(TradingService trading, PriceStreamHandler stream) {
        UserUpdates updates = new UserUpdates(trading, stream);
        stream.onAuthenticated(updates::accountChanged);
        return updates;
    }

    @Bean
    OrderEventListener orderEventListener(TradingService trading, UserUpdates updates, JsonMapper json) {
        return new OrderEventListener(trading, updates, json);
    }

    @Bean
    GuestCleanup guestCleanup(TradingService trading) {
        return new GuestCleanup(trading);
    }

    /** Declared here too (same settings as the engine's), so whichever service starts first creates it. */
    @Bean
    NewTopic ordersTopic() {
        return TopicBuilder.name(Topics.ORDERS)
                .partitions(3)
                .replicas(1)
                .config(TopicConfig.RETENTION_MS_CONFIG, String.valueOf(Duration.ofDays(1).toMillis()))
                .config(TopicConfig.RETENTION_BYTES_CONFIG, String.valueOf(64L * 1024 * 1024))
                .config(TopicConfig.SEGMENT_BYTES_CONFIG, String.valueOf(16L * 1024 * 1024))
                .build();
    }
}

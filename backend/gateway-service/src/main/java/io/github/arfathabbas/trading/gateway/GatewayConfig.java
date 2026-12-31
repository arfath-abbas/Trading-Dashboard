package io.github.arfathabbas.trading.gateway;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.gateway.history.TradeHistoryRepository;
import io.github.arfathabbas.trading.gateway.prices.DepthBatchListener;
import io.github.arfathabbas.trading.gateway.prices.DepthBoard;
import io.github.arfathabbas.trading.gateway.history.TradeHistoryWriter;
import io.github.arfathabbas.trading.gateway.prices.PriceBatchListener;
import io.github.arfathabbas.trading.gateway.prices.PriceBoard;
import io.github.arfathabbas.trading.gateway.prices.PriceBroadcaster;
import io.github.arfathabbas.trading.gateway.prices.RedisPriceStore;
import io.github.arfathabbas.trading.gateway.security.GuestTokens;
import io.github.arfathabbas.trading.gateway.stream.PriceStreamHandler;
import java.time.Clock;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.kafka.listener.DefaultErrorHandler;
import org.springframework.util.backoff.FixedBackOff;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
class GatewayConfig {

    private static final Logger log = LoggerFactory.getLogger(GatewayConfig.class);

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    PriceBoard priceBoard() {
        return new PriceBoard();
    }

    @Bean
    RedisPriceStore redisPriceStore(StringRedisTemplate redis, JsonMapper json) {
        return new RedisPriceStore(redis, json);
    }

    @Bean
    PriceBatchListener priceBatchListener(PriceBoard board, JsonMapper json) {
        return new PriceBatchListener(board, json);
    }

    @Bean
    DepthBoard depthBoard() {
        return new DepthBoard();
    }

    @Bean
    DepthBatchListener depthBatchListener(DepthBoard board, JsonMapper json) {
        return new DepthBatchListener(board, json);
    }

    @Bean
    PriceStreamHandler priceStreamHandler(PriceBoard board, DepthBoard depth, JsonMapper json, GuestTokens tokens,
            GatewayProperties properties) {
        return new PriceStreamHandler(board, depth, json, tokens, Instruments.all(), properties.maxSubscribedSymbols());
    }

    @Bean
    PriceBroadcaster priceBroadcaster(PriceBoard board, DepthBoard depth, RedisPriceStore store, PriceStreamHandler stream) {
        return new PriceBroadcaster(board, depth, store, stream);
    }

    /**
     * When a Kafka batch can't be processed (e.g. Postgres is down), retry it every 2 s for about
     * 30 s, then log and skip it so the listener doesn't stay stuck.
     */
    @Bean
    DefaultErrorHandler kafkaErrorHandler() {
        return new DefaultErrorHandler(new FixedBackOff(2_000, 15));
    }

    /** Shows the last known prices straight after a restart, before the next price batches arrive. */
    @Bean
    ApplicationRunner restorePricesFromRedis(PriceBoard board, RedisPriceStore store) {
        return args -> {
            try {
                board.restore(store.loadAll(Instruments.all().stream().map(Instrument::symbol).toList()));
            } catch (RuntimeException e) {
                log.warn("Could not load saved prices from Redis; starting empty: {}", e.getMessage());
            }
        };
    }

    /** Trade history in Postgres; on unless {@code gateway.history.enabled=false}. */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnProperty(name = "gateway.history.enabled", havingValue = "true", matchIfMissing = true)
    static class HistoryConfig {

        @Bean
        TradeHistoryRepository tradeHistoryRepository(JdbcTemplate jdbc) {
            return new TradeHistoryRepository(jdbc);
        }

        @Bean
        TradeHistoryWriter tradeHistoryWriter(TradeHistoryRepository repository, JsonMapper json, Clock clock,
                GatewayProperties properties) {
            return new TradeHistoryWriter(repository, json, clock,
                    properties.history().tradesRetention(), properties.history().candlesRetention());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableWebSocket
    static class WebSocketConfig implements WebSocketConfigurer {

        /** Largest message a browser may send; a subscribe for 200 symbols is about 2 KB. */
        private static final int MAX_TEXT_MESSAGE_BYTES = 16 * 1024;

        private final PriceStreamHandler handler;
        private final GatewayProperties properties;

        WebSocketConfig(PriceStreamHandler handler, GatewayProperties properties) {
            this.handler = handler;
            this.properties = properties;
        }

        @Override
        public void registerWebSocketHandlers(WebSocketHandlerRegistry registry) {
            registry.addHandler(handler, "/ws/prices")
                    .setAllowedOrigins(properties.allowedOrigins().toArray(String[]::new));
        }

        @Bean
        ServletServerContainerFactoryBean webSocketContainer() {
            ServletServerContainerFactoryBean container = new ServletServerContainerFactoryBean();
            container.setMaxTextMessageBufferSize(MAX_TEXT_MESSAGE_BYTES);
            return container;
        }
    }
}

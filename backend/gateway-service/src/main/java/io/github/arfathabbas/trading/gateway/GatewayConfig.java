package io.github.arfathabbas.trading.gateway;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.gateway.prices.PriceBoard;
import io.github.arfathabbas.trading.gateway.prices.PriceBroadcaster;
import io.github.arfathabbas.trading.gateway.prices.RedisPriceStore;
import io.github.arfathabbas.trading.gateway.prices.TradeListener;
import io.github.arfathabbas.trading.gateway.stream.PriceStreamHandler;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.ApplicationRunner;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.web.socket.config.annotation.EnableWebSocket;
import org.springframework.web.socket.config.annotation.WebSocketConfigurer;
import org.springframework.web.socket.config.annotation.WebSocketHandlerRegistry;
import org.springframework.web.socket.server.standard.ServletServerContainerFactoryBean;
import tools.jackson.databind.json.JsonMapper;

@Configuration(proxyBeanMethods = false)
class GatewayConfig {

    private static final Logger log = LoggerFactory.getLogger(GatewayConfig.class);

    @Bean
    PriceBoard priceBoard() {
        return new PriceBoard();
    }

    @Bean
    RedisPriceStore redisPriceStore(StringRedisTemplate redis, JsonMapper json) {
        return new RedisPriceStore(redis, json);
    }

    @Bean
    TradeListener tradeListener(PriceBoard board) {
        return new TradeListener(board);
    }

    @Bean
    PriceStreamHandler priceStreamHandler(PriceBoard board, JsonMapper json, GatewayProperties properties) {
        return new PriceStreamHandler(board, json, Instruments.all(), properties.maxSubscribedSymbols());
    }

    @Bean
    PriceBroadcaster priceBroadcaster(PriceBoard board, RedisPriceStore store, PriceStreamHandler stream) {
        return new PriceBroadcaster(board, store, stream);
    }

    /** Shows the last known prices straight after a restart, before the next trades arrive. */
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

package io.github.arfathabbas.trading.gateway;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Gateway settings ({@code gateway.*}).
 *
 * @param allowedOrigins        browser origins allowed to open the price WebSocket
 * @param flushInterval         how often batched price changes are pushed to browsers
 * @param heartbeatInterval     how often every browser gets a heartbeat message
 * @param maxSubscribedSymbols  most symbols one browser may subscribe to at once
 * @param history               trade history settings
 */
@ConfigurationProperties("gateway")
public record GatewayProperties(
        List<String> allowedOrigins,
        Duration flushInterval,
        Duration heartbeatInterval,
        int maxSubscribedSymbols,
        History history) {

    /**
     * @param enabled           whether trades and candles are saved to Postgres
     * @param tradesRetention   how long individual trades are kept
     * @param candlesRetention  how long one-minute candles are kept
     */
    public record History(boolean enabled, Duration tradesRetention, Duration candlesRetention) {
    }
}

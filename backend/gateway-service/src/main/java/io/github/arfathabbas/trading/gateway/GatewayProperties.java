package io.github.arfathabbas.trading.gateway;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Gateway settings ({@code gateway.*}).
 *
 * @param allowedOrigins     browser origins allowed to open the price WebSocket
 * @param flushInterval      how often batched price changes are pushed to browsers
 * @param maxSubscribedSymbols  most symbols one browser may subscribe to at once
 */
@ConfigurationProperties("gateway")
public record GatewayProperties(List<String> allowedOrigins, Duration flushInterval, int maxSubscribedSymbols) {
}

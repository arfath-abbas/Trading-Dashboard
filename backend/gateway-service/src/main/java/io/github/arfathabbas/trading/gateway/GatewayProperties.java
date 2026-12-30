package io.github.arfathabbas.trading.gateway;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Gateway settings ({@code gateway.*}).
 *
 * @param allowedOrigins        browser origins allowed to open the price WebSocket and call the API
 * @param flushInterval         how often batched price changes are pushed to browsers
 * @param heartbeatInterval     how often every browser gets a heartbeat message
 * @param maxSubscribedSymbols  most symbols one browser may subscribe to at once
 * @param history               trade history settings
 * @param guests                guest account settings
 * @param security              token settings
 */
@ConfigurationProperties("gateway")
public record GatewayProperties(
        List<String> allowedOrigins,
        Duration flushInterval,
        Duration heartbeatInterval,
        int maxSubscribedSymbols,
        History history,
        Guests guests,
        Security security) {

    /**
     * @param enabled           whether trades and candles are saved to Postgres
     * @param tradesRetention   how long individual trades are kept
     * @param candlesRetention  how long one-minute candles are kept
     */
    public record History(boolean enabled, Duration tradesRetention, Duration candlesRetention) {
    }

    /**
     * @param lifetime            how long a guest account and its token last
     * @param startingCashCents   cash each guest starts with
     * @param startingHoldings    how many different instruments a guest starts holding
     * @param startingShares      shares of each of those instruments
     * @param perAddressPerHour   most guest accounts one IP address may create per hour
     * @param marketProtection    how far from the current price a market order may trade, as a
     *                            fraction (0.05 = 5%); it is also what the risk check sets aside
     */
    public record Guests(Duration lifetime, long startingCashCents, int startingHoldings, long startingShares,
            int perAddressPerHour, double marketProtection) {
    }

    /** @param jwtSecret Base64 key of at least 32 bytes for signing guest tokens; random if empty */
    public record Security(String jwtSecret) {
    }
}

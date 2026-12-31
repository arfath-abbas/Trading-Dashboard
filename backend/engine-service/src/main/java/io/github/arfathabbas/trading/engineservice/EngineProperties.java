package io.github.arfathabbas.trading.engineservice;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Engine settings ({@code engine.*}).
 *
 * @param shards  number of engine threads; instruments are split evenly between them
 * @param bots    bot settings
 * @param prices  conflated price feed settings
 * @param depth   order book feed settings
 */
@ConfigurationProperties("engine")
public record EngineProperties(int shards, Bots bots, Feed prices, Feed depth) {

    public EngineProperties {
        if (shards < 1) {
            throw new IllegalArgumentException("engine.shards must be at least 1");
        }
    }

    /**
     * @param enabled          whether bots trade
     * @param ordersPerSecond  target order messages per second across all shards (limit, market and
     *                         cancel each count as one); 0 means as fast as possible (stress mode)
     * @param seed             random seed, so a run's orders can be repeated
     * @param busyInstruments  how many instruments get most of the activity
     * @param busyWeight       how many times more often a busy instrument is picked than a quiet one
     * @param trendShare       share of taker orders sent by trend followers (they trade with the recent move)
     * @param priceImpactBps   how far each taker order moves the market makers' fair price, in basis points
     * @param newsInterval     average time between sector news events; zero turns news off
     * @param newsMaxMove      largest price move a news event causes, as a fraction (0.03 = 3%)
     */
    public record Bots(boolean enabled, int ordersPerSecond, long seed, int busyInstruments, int busyWeight,
            double trendShare, double priceImpactBps, Duration newsInterval, double newsMaxMove) {
    }

    /**
     * @param flushInterval        how often each shard publishes what changed
     * @param fullRefreshInterval  how often each shard publishes everything, changed or not
     */
    public record Feed(Duration flushInterval, Duration fullRefreshInterval) {
    }
}

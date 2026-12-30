package io.github.arfathabbas.trading.engineservice;

import io.micrometer.core.instrument.FunctionCounter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.binder.MeterBinder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Reports engine throughput: logs orders/s and trades/s every 10 seconds and exposes the totals
 * as metrics {@code engine.orders} and {@code engine.trades} (see /actuator/metrics).
 */
public class EngineStats implements MeterBinder {

    private static final Logger log = LoggerFactory.getLogger(EngineStats.class);

    private final ShardedEngine engine;
    private long lastOrders;
    private long lastTrades;
    private long lastNanos = System.nanoTime();

    public EngineStats(ShardedEngine engine) {
        this.engine = engine;
    }

    @Override
    public void bindTo(MeterRegistry registry) {
        FunctionCounter.builder("engine.orders", engine, ShardedEngine::ordersSent)
                .description("Orders sent to the engine (limit, market and cancel each count)")
                .register(registry);
        FunctionCounter.builder("engine.trades", engine, ShardedEngine::tradesMade)
                .description("Trades made by the engine")
                .register(registry);
    }

    @Scheduled(fixedRate = 10_000, initialDelay = 10_000)
    public void logRates() {
        long now = System.nanoTime();
        long orders = engine.ordersSent();
        long trades = engine.tradesMade();
        double seconds = (now - lastNanos) / 1e9;
        log.info("Engine: {} orders/s, {} trades/s across {} shards",
                Math.round((orders - lastOrders) / seconds), Math.round((trades - lastTrades) / seconds),
                engine.shardCount());
        lastOrders = orders;
        lastTrades = trades;
        lastNanos = now;
    }
}

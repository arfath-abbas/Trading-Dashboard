package io.github.arfathabbas.trading.gateway.prices;

import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import io.github.arfathabbas.trading.gateway.stream.PriceStreamHandler;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Every flush interval (~100 ms), takes the rows that changed, saves them to Redis and pushes them
 * to subscribed browsers in one batch, and pushes changed order books to browsers following them.
 * A Redis outage is logged but does not stop live prices. Also sends the WebSocket heartbeat.
 */
public class PriceBroadcaster {

    private static final Logger log = LoggerFactory.getLogger(PriceBroadcaster.class);

    private final PriceBoard board;
    private final DepthBoard depth;
    private final RedisPriceStore store;
    private final PriceStreamHandler stream;

    public PriceBroadcaster(PriceBoard board, DepthBoard depth, RedisPriceStore store, PriceStreamHandler stream) {
        this.board = board;
        this.depth = depth;
        this.store = store;
        this.stream = stream;
    }

    @Scheduled(fixedRateString = "${gateway.flush-interval}")
    public void flush() {
        stream.broadcastDepth(depth.drainChanges());
        List<InstrumentPrice> changes = board.drainChanges();
        if (changes.isEmpty()) {
            return;
        }
        try {
            store.saveAll(changes);
        } catch (RuntimeException e) {
            log.warn("Could not save {} prices to Redis: {}", changes.size(), e.getMessage());
        }
        stream.broadcast(changes);
    }

    /** Lets browsers tell a quiet connection from a dead one (#29). */
    @Scheduled(fixedRateString = "${gateway.heartbeat-interval}")
    public void heartbeat() {
        stream.heartbeat();
    }
}

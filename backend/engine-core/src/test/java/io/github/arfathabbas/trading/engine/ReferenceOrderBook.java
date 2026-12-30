package io.github.arfathabbas.trading.engine;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;

/**
 * A deliberately simple order book for tests: one plain list of waiting orders, searched in full
 * every time. Slow, but easy to check by eye, so it acts as the "right answer" for {@link OrderBook}.
 */
final class ReferenceOrderBook {

    private record Waiting(long orderId, Side side, long priceCents, long sequence, long[] remaining) {
    }

    private final List<Waiting> waiting = new ArrayList<>();
    private final List<Trade> trades = new ArrayList<>();
    private long sequence;
    private long nextTradeId = 1;

    List<Trade> trades() {
        return trades;
    }

    long submitLimit(long orderId, Side side, long priceCents, long quantity) {
        long remaining = match(orderId, side, priceCents, quantity);
        if (remaining > 0) {
            waiting.add(new Waiting(orderId, side, priceCents, sequence++, new long[] {remaining}));
        }
        return remaining;
    }

    long submitMarket(long orderId, Side side, long quantity) {
        return match(orderId, side, side == Side.BUY ? Long.MAX_VALUE : Long.MIN_VALUE, quantity);
    }

    boolean cancel(long orderId) {
        return waiting.removeIf(w -> w.orderId() == orderId);
    }

    long bestBidCents() {
        return waiting.stream().filter(w -> w.side() == Side.BUY).mapToLong(Waiting::priceCents).max().orElse(0);
    }

    long bestAskCents() {
        return waiting.stream().filter(w -> w.side() == Side.SELL).mapToLong(Waiting::priceCents).min().orElse(0);
    }

    int orderCount() {
        return waiting.size();
    }

    private long match(long orderId, Side side, long limit, long quantity) {
        long remaining = quantity;
        while (remaining > 0) {
            Optional<Waiting> best = bestOpposite(side);
            if (best.isEmpty()) {
                break;
            }
            Waiting w = best.get();
            boolean crosses = side == Side.BUY ? w.priceCents() <= limit : w.priceCents() >= limit;
            if (!crosses) {
                break;
            }
            long traded = Math.min(remaining, w.remaining()[0]);
            remaining -= traded;
            w.remaining()[0] -= traded;
            if (w.remaining()[0] == 0) {
                waiting.remove(w);
            }
            long buyId = side == Side.BUY ? orderId : w.orderId();
            long sellId = side == Side.SELL ? orderId : w.orderId();
            trades.add(new Trade(nextTradeId++, buyId, sellId, w.priceCents(), traded));
        }
        return remaining;
    }

    private Optional<Waiting> bestOpposite(Side side) {
        Side other = side == Side.BUY ? Side.SELL : Side.BUY;
        Comparator<Waiting> byPrice = Comparator.comparingLong(Waiting::priceCents);
        if (other == Side.BUY) {
            byPrice = byPrice.reversed();
        }
        return waiting.stream()
                .filter(w -> w.side() == other)
                .min(byPrice.thenComparingLong(Waiting::sequence));
    }
}

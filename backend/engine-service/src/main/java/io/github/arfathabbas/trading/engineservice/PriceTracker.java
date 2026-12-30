package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import java.time.Instant;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Latest market data per instrument for one shard, and which instruments changed since the last
 * {@link #drain}. This is where the engine conflates (#34): many trades or quote changes between
 * two drains become one row. Not thread-safe: belongs to its shard's thread.
 */
final class PriceTracker {

    private static final class State {
        final String symbol;
        long lastPriceCents;
        long lastQuantity;
        long volume;
        long tradeCount;
        long bestBidCents;
        long bestAskCents;
        boolean changed;

        State(String symbol, long startPriceCents) {
            this.symbol = symbol;
            this.lastPriceCents = startPriceCents;
        }

        InstrumentPrice toPrice(Instant asOf) {
            return new InstrumentPrice(symbol, lastPriceCents, lastQuantity, volume, tradeCount,
                    bestBidCents, bestAskCents, asOf);
        }
    }

    private final Map<String, State> states = new LinkedHashMap<>();
    private final List<State> changed = new ArrayList<>();

    PriceTracker(List<Instrument> instruments) {
        for (Instrument instrument : instruments) {
            states.put(instrument.symbol(), new State(instrument.symbol(), instrument.startPriceCents()));
        }
    }

    void onTrade(String symbol, long priceCents, long quantity) {
        State state = states.get(symbol);
        state.lastPriceCents = priceCents;
        state.lastQuantity = quantity;
        state.volume += quantity;
        state.tradeCount++;
        markChanged(state);
    }

    long lastPriceCents(String symbol) {
        return states.get(symbol).lastPriceCents;
    }

    void onBestPrices(String symbol, long bestBidCents, long bestAskCents) {
        State state = states.get(symbol);
        if (state.bestBidCents != bestBidCents || state.bestAskCents != bestAskCents) {
            state.bestBidCents = bestBidCents;
            state.bestAskCents = bestAskCents;
            markChanged(state);
        }
    }

    /**
     * Returns the instruments that changed since the previous drain (or all of them if
     * {@code all}), and forgets the changes.
     */
    List<InstrumentPrice> drain(boolean all, Instant asOf) {
        List<InstrumentPrice> prices = new ArrayList<>(all ? states.size() : changed.size());
        if (all) {
            for (State state : states.values()) {
                prices.add(state.toPrice(asOf));
            }
        } else {
            for (State state : changed) {
                prices.add(state.toPrice(asOf));
            }
        }
        for (State state : changed) {
            state.changed = false;
        }
        changed.clear();
        return prices;
    }

    private void markChanged(State state) {
        if (!state.changed) {
            state.changed = true;
            changed.add(state);
        }
    }
}

package io.github.arfathabbas.trading.gateway.prices;

import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * The latest {@link InstrumentPrice} per instrument, plus which rows changed since the last push
 * to browsers. The engine already conflates (#34); this conflates again across the batches that
 * arrive between two pushes. Safe for one writer (the Kafka listener) and any number of readers.
 */
public class PriceBoard {

    private final ConcurrentMap<String, InstrumentPrice> latest = new ConcurrentHashMap<>();
    private final Set<String> changed = ConcurrentHashMap.newKeySet();

    public void apply(InstrumentPrice price) {
        latest.put(price.symbol(), price);
        changed.add(price.symbol());
    }

    /** Returns the rows changed since the previous call, and forgets them. */
    public List<InstrumentPrice> drainChanges() {
        List<InstrumentPrice> rows = new ArrayList<>();
        Iterator<String> it = changed.iterator();
        while (it.hasNext()) {
            String symbol = it.next();
            // Remove before reading: an update arriving in between marks it changed again for next time
            it.remove();
            InstrumentPrice row = latest.get(symbol);
            if (row != null) {
                rows.add(row);
            }
        }
        return rows;
    }

    /** Current row for one symbol, or null if not seen yet. */
    public InstrumentPrice get(String symbol) {
        return latest.get(symbol);
    }

    /** Current rows for the given symbols; symbols not seen yet are left out. */
    public List<InstrumentPrice> snapshot(Collection<String> symbols) {
        List<InstrumentPrice> rows = new ArrayList<>(symbols.size());
        for (String symbol : symbols) {
            InstrumentPrice row = latest.get(symbol);
            if (row != null) {
                rows.add(row);
            }
        }
        return rows;
    }

    /** Loads rows saved earlier (e.g. from Redis at startup). Rows already updated live win. */
    public void restore(Collection<InstrumentPrice> rows) {
        for (InstrumentPrice row : rows) {
            latest.putIfAbsent(row.symbol(), row);
        }
    }
}

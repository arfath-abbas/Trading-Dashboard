package io.github.arfathabbas.trading.gateway.prices;

import io.github.arfathabbas.trading.contracts.TradeEvent;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * The latest {@link PriceRow} per instrument, plus which rows changed since the last push.
 *
 * <p>This is where conflation happens: if an instrument trades five times between two pushes,
 * only its final row is sent. Safe for one writer (the Kafka listener) and any number of readers.
 *
 * <p>Known gap: Kafka delivers at least once, so a redelivered trade is counted twice in
 * {@code volume}. Milestone 4 adds de-duplication.
 */
public class PriceBoard {

    private final ConcurrentMap<String, PriceRow> latest = new ConcurrentHashMap<>();
    private final Set<String> changed = ConcurrentHashMap.newKeySet();

    public void apply(TradeEvent trade) {
        latest.compute(trade.symbol(), (symbol, row) -> row == null ? PriceRow.first(trade) : row.after(trade));
        changed.add(trade.symbol());
    }

    /** Returns the rows changed since the previous call, and forgets them. */
    public List<PriceRow> drainChanges() {
        List<PriceRow> rows = new ArrayList<>();
        Iterator<String> it = changed.iterator();
        while (it.hasNext()) {
            String symbol = it.next();
            // Remove before reading: a trade arriving in between marks it changed again for next time
            it.remove();
            PriceRow row = latest.get(symbol);
            if (row != null) {
                rows.add(row);
            }
        }
        return rows;
    }

    /** Current rows for the given symbols; symbols that have not traded yet are left out. */
    public List<PriceRow> snapshot(Collection<String> symbols) {
        List<PriceRow> rows = new ArrayList<>(symbols.size());
        for (String symbol : symbols) {
            PriceRow row = latest.get(symbol);
            if (row != null) {
                rows.add(row);
            }
        }
        return rows;
    }

    /** Loads rows saved earlier (e.g. from Redis at startup). Rows already updated by live trades win. */
    public void restore(Collection<PriceRow> rows) {
        for (PriceRow row : rows) {
            latest.putIfAbsent(row.symbol(), row);
        }
    }
}

package io.github.arfathabbas.trading.gateway.prices;

import io.github.arfathabbas.trading.contracts.BookDepth;
import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.ConcurrentMap;

/**
 * The latest top of every order book (#40), plus which ones changed since the last push to
 * browsers. Safe for one writer (the Kafka listener) and any number of readers.
 */
public class DepthBoard {

    private final ConcurrentMap<String, BookDepth> latest = new ConcurrentHashMap<>();
    private final Set<String> changed = ConcurrentHashMap.newKeySet();

    public void apply(BookDepth depth) {
        latest.put(depth.symbol(), depth);
        changed.add(depth.symbol());
    }

    /** Current book for one symbol, or null if not seen yet. */
    public BookDepth get(String symbol) {
        return latest.get(symbol);
    }

    /** Returns the books changed since the previous call, and forgets them. */
    public List<BookDepth> drainChanges() {
        List<BookDepth> books = new ArrayList<>();
        Iterator<String> it = changed.iterator();
        while (it.hasNext()) {
            String symbol = it.next();
            it.remove();
            BookDepth book = latest.get(symbol);
            if (book != null) {
                books.add(book);
            }
        }
        return books;
    }
}

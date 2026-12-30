package io.github.arfathabbas.trading.gateway.stream;

import io.github.arfathabbas.trading.gateway.prices.PriceRow;
import java.util.List;

/**
 * JSON messages on the price WebSocket ({@code /ws/prices}).
 *
 * <p>Browser to server: {@code {"type":"subscribe","symbols":["NOVA", ...]}}. Each subscribe
 * replaces the previous list, so the browser sends its whole visible set every time it scrolls.
 *
 * <p>Server to browser: {@code {"type":"snapshot","prices":[...]}} right after a subscribe, then
 * {@code {"type":"updates","prices":[...]}} every flush interval with only the rows that changed.
 */
public final class StreamMessages {

    public static final String SUBSCRIBE = "subscribe";
    public static final String SNAPSHOT = "snapshot";
    public static final String UPDATES = "updates";

    private StreamMessages() {
    }

    /** A message from the browser. */
    public record ClientMessage(String type, List<String> symbols) {
    }

    /** A batch of price rows sent to the browser. */
    public record PricesMessage(String type, List<PriceRow> prices) {

        static PricesMessage snapshot(List<PriceRow> prices) {
            return new PricesMessage(SNAPSHOT, prices);
        }

        static PricesMessage updates(List<PriceRow> prices) {
            return new PricesMessage(UPDATES, prices);
        }
    }
}

package io.github.arfathabbas.trading.gateway.stream;

import io.github.arfathabbas.trading.contracts.BookDepth;
import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import java.util.List;

/**
 * JSON messages on the price WebSocket ({@code /ws/prices}).
 *
 * <p>Browser to server: {@code {"type":"subscribe","symbols":["NOVA", ...]}}. Each subscribe
 * replaces the previous list, so the browser sends its whole visible set every time it scrolls.
 *
 * <p>Server to browser: {@code {"type":"snapshot","prices":[...]}} right after a subscribe, then
 * {@code {"type":"updates","prices":[...]}} every flush interval with only the rows that changed,
 * and {@code {"type":"heartbeat"}} every heartbeat interval so the browser can tell a quiet
 * connection from a dead one.
 *
 * <p>With a guest session: browser sends {@code {"type":"auth","token":"..."}}; server answers
 * {@code {"type":"authenticated",...}} and then {@code {"type":"account","account":...,"orders":[...]}}
 * whenever the user's balances or orders change.
 */
public final class StreamMessages {

    public static final String SUBSCRIBE = "subscribe";
    public static final String SNAPSHOT = "snapshot";
    public static final String UPDATES = "updates";
    public static final String HEARTBEAT = "heartbeat";
    public static final String AUTH = "auth";
    public static final String AUTHENTICATED = "authenticated";
    public static final String DEPTH = "depth";

    private StreamMessages() {
    }

    /**
     * A message from the browser: {@code subscribe} with symbols, {@code auth} with a token, or
     * {@code depth} with one symbol whose order book to follow (null symbol = stop).
     */
    public record ClientMessage(String type, List<String> symbols, String token, String symbol) {
    }

    /** The followed order book: right after a {@code depth} request, then whenever it changes. */
    public record DepthMessage(String type, String symbol, BookDepth depth) {

        static DepthMessage of(String symbol, BookDepth depth) {
            return new DepthMessage(DEPTH, symbol, depth);
        }
    }

    /** Confirms a valid token; account updates follow as {@code {"type":"account",...}}. */
    public record AuthenticatedMessage(String type, String accountId) {
    }

    /** A batch of price rows sent to the browser. */
    public record PricesMessage(String type, List<InstrumentPrice> prices) {

        static PricesMessage snapshot(List<InstrumentPrice> prices) {
            return new PricesMessage(SNAPSHOT, prices);
        }

        static PricesMessage updates(List<InstrumentPrice> prices) {
            return new PricesMessage(UPDATES, prices);
        }
    }

    /** Sent regularly to every browser. */
    public record HeartbeatMessage(String type) {

        static final HeartbeatMessage INSTANCE = new HeartbeatMessage(HEARTBEAT);
    }
}

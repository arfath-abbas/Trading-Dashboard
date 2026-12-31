package io.github.arfathabbas.trading.gateway.stream;

import io.github.arfathabbas.trading.contracts.BookDepth;
import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import io.github.arfathabbas.trading.gateway.prices.DepthBoard;
import io.github.arfathabbas.trading.gateway.prices.PriceBoard;
import io.github.arfathabbas.trading.gateway.security.GuestTokens;
import io.github.arfathabbas.trading.gateway.stream.StreamMessages.AuthenticatedMessage;
import io.github.arfathabbas.trading.gateway.stream.StreamMessages.ClientMessage;
import io.github.arfathabbas.trading.gateway.stream.StreamMessages.HeartbeatMessage;
import io.github.arfathabbas.trading.gateway.stream.StreamMessages.PricesMessage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Consumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.handler.ConcurrentWebSocketSessionDecorator;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * The WebSocket ({@code /ws/prices}). Market data is public: any browser can subscribe to symbols
 * and gets matching price rows. A browser with a guest session also sends its token
 * ({@code {"type":"auth","token":"..."}}, #17); the token is checked and from then on that
 * connection also receives the user's own balance and order updates. The token goes in a message,
 * not the URL, so it doesn't end up in server or proxy logs. See {@link StreamMessages}.
 *
 * <p>Each session is wrapped so sends from different threads are safe, and a browser that cannot
 * keep up (5 s send time or 512 KB buffered) is disconnected instead of slowing everyone else.
 * Invalid messages and invalid tokens close the connection.
 */
public class PriceStreamHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(PriceStreamHandler.class);
    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int BUFFER_SIZE_LIMIT_BYTES = 512 * 1024;

    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final PriceBoard board;
    private final DepthBoard depth;
    private final JsonMapper json;
    private final GuestTokens tokens;
    private final Set<String> knownSymbols;
    private final int maxSubscribedSymbols;
    private volatile Consumer<UUID> onAuthenticated = account -> { };

    public PriceStreamHandler(PriceBoard board, DepthBoard depth, JsonMapper json, GuestTokens tokens,
            List<Instrument> instruments, int maxSubscribedSymbols) {
        this.board = board;
        this.depth = depth;
        this.json = json;
        this.tokens = tokens;
        this.knownSymbols = Set.copyOf(instruments.stream().map(Instrument::symbol).toList());
        this.maxSubscribedSymbols = maxSubscribedSymbols;
    }

    /** Called with the account each time a browser authenticates, e.g. to send it the current balances. */
    public void onAuthenticated(Consumer<UUID> listener) {
        this.onAuthenticated = listener;
    }

    @Override
    public void afterConnectionEstablished(WebSocketSession session) {
        WebSocketSession safe = new ConcurrentWebSocketSessionDecorator(session, SEND_TIME_LIMIT_MS, BUFFER_SIZE_LIMIT_BYTES);
        clients.put(session.getId(), new Client(safe));
    }

    @Override
    protected void handleTextMessage(WebSocketSession session, TextMessage message) throws IOException {
        Client client = clients.get(session.getId());
        if (client == null) {
            return;
        }

        ClientMessage request;
        try {
            request = json.readValue(message.getPayload(), ClientMessage.class);
        } catch (JacksonException e) {
            close(client, CloseStatus.BAD_DATA.withReason("Message is not valid JSON"));
            return;
        }
        if (StreamMessages.AUTH.equals(request.type())) {
            authenticate(client, request.token());
        } else if (StreamMessages.DEPTH.equals(request.type())) {
            followDepth(client, request.symbol());
        } else if (StreamMessages.SUBSCRIBE.equals(request.type()) && request.symbols() != null) {
            subscribe(client, request.symbols());
        } else {
            close(client, CloseStatus.BAD_DATA.withReason("Expected a subscribe or auth message"));
        }
    }

    private void subscribe(Client client, List<String> requested) throws IOException {
        if (requested.size() > maxSubscribedSymbols) {
            close(client, CloseStatus.POLICY_VIOLATION.withReason("At most " + maxSubscribedSymbols + " symbols"));
            return;
        }
        Set<String> symbols = new LinkedHashSet<>();
        for (String symbol : requested) {
            if (Instrument.isValidSymbol(symbol) && knownSymbols.contains(symbol)) {
                symbols.add(symbol);
            }
        }
        client.symbols = Set.copyOf(symbols);
        send(client, PricesMessage.snapshot(board.snapshot(symbols)));
    }

    /** One order book per connection (the instrument page on screen); null or unknown stops it. */
    private void followDepth(Client client, String symbol) {
        if (symbol == null || !Instrument.isValidSymbol(symbol) || !knownSymbols.contains(symbol)) {
            client.depthSymbol = null;
            return;
        }
        client.depthSymbol = symbol;
        send(client, StreamMessages.DepthMessage.of(symbol, depth.get(symbol)));
    }

    /** Sends each browser following one of these books its new snapshot. */
    public void broadcastDepth(List<BookDepth> changed) {
        if (changed.isEmpty()) {
            return;
        }
        Map<String, BookDepth> bySymbol = new java.util.HashMap<>();
        changed.forEach(book -> bySymbol.put(book.symbol(), book));
        for (Client client : clients.values()) {
            String symbol = client.depthSymbol;
            BookDepth book = symbol == null ? null : bySymbol.get(symbol);
            if (book != null) {
                send(client, StreamMessages.DepthMessage.of(symbol, book));
            }
        }
    }

    private void authenticate(Client client, String token) throws IOException {
        Optional<UUID> account = tokens.accountOf(token);
        if (account.isEmpty()) {
            close(client, CloseStatus.POLICY_VIOLATION.withReason("Invalid or expired session"));
            return;
        }
        client.account = account.get();
        send(client, new AuthenticatedMessage(StreamMessages.AUTHENTICATED, account.get().toString()));
        onAuthenticated.accept(account.get());
    }

    /** Sends each subscribed browser the changed rows it is watching, in one message. */
    public void broadcast(List<InstrumentPrice> changes) {
        for (Client client : clients.values()) {
            Set<String> watching = client.symbols;
            if (watching.isEmpty()) {
                continue;
            }
            List<InstrumentPrice> rows = new ArrayList<>();
            for (InstrumentPrice row : changes) {
                if (watching.contains(row.symbol())) {
                    rows.add(row);
                }
            }
            if (!rows.isEmpty()) {
                send(client, PricesMessage.updates(rows));
            }
        }
    }

    /** Whether any open connection belongs to this account. */
    public boolean hasAccount(UUID account) {
        return clients.values().stream().anyMatch(c -> account.equals(c.account));
    }

    /** Sends a message to every connection of one account. */
    public void sendToAccount(UUID account, Object message) {
        TextMessage text = null;
        for (Client client : clients.values()) {
            if (account.equals(client.account)) {
                if (text == null) {
                    text = new TextMessage(json.writeValueAsString(message));
                }
                sendRaw(client, text);
            }
        }
    }

    /** Sends a heartbeat to every connected browser, subscribed or not. */
    public void heartbeat() {
        if (clients.isEmpty()) {
            return;
        }
        TextMessage message = new TextMessage(json.writeValueAsString(HeartbeatMessage.INSTANCE));
        for (Client client : clients.values()) {
            sendRaw(client, message);
        }
    }

    @Override
    public void handleTransportError(WebSocketSession session, Throwable exception) {
        log.debug("WebSocket transport error on {}: {}", session.getId(), exception.getMessage());
        clients.remove(session.getId());
    }

    @Override
    public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
        clients.remove(session.getId());
    }

    int connectedClients() {
        return clients.size();
    }

    private void send(Client client, Object message) {
        sendRaw(client, new TextMessage(json.writeValueAsString(message)));
    }

    private void sendRaw(Client client, TextMessage message) {
        if (!client.session.isOpen()) {
            return;
        }
        try {
            client.session.sendMessage(message);
        } catch (IOException | RuntimeException e) {
            // Includes SessionLimitExceededException for slow browsers; the decorator closes the session
            log.debug("Dropping WebSocket {}: {}", client.session.getId(), e.getMessage());
            clients.remove(client.session.getId());
        }
    }

    private void close(Client client, CloseStatus status) throws IOException {
        clients.remove(client.session.getId());
        client.session.close(status);
    }

    private static final class Client {
        private final WebSocketSession session;
        /** Replaced as a whole on each subscribe; read by the broadcast thread. */
        private volatile Set<String> symbols = Set.of();
        /** Set once the browser sends a valid token. */
        private volatile UUID account;
        /** The order book this browser follows, if any. */
        private volatile String depthSymbol;

        private Client(WebSocketSession session) {
            this.session = session;
        }
    }
}

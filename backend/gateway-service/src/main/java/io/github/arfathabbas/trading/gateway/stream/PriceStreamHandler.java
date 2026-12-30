package io.github.arfathabbas.trading.gateway.stream;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import io.github.arfathabbas.trading.gateway.prices.PriceBoard;

import io.github.arfathabbas.trading.gateway.stream.StreamMessages.ClientMessage;
import io.github.arfathabbas.trading.gateway.stream.StreamMessages.HeartbeatMessage;
import io.github.arfathabbas.trading.gateway.stream.StreamMessages.PricesMessage;
import java.io.IOException;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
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
 * The price WebSocket. Keeps each browser's subscribed symbols and pushes matching rows to it.
 * See {@link StreamMessages} for the message format.
 *
 * <p>Each session is wrapped so sends from different threads are safe, and a browser that cannot
 * keep up (5 s send time or 512 KB buffered) is disconnected instead of slowing everyone else.
 * Invalid messages close the connection.
 */
public class PriceStreamHandler extends TextWebSocketHandler {

    private static final Logger log = LoggerFactory.getLogger(PriceStreamHandler.class);
    private static final int SEND_TIME_LIMIT_MS = 5_000;
    private static final int BUFFER_SIZE_LIMIT_BYTES = 512 * 1024;

    private final Map<String, Client> clients = new ConcurrentHashMap<>();
    private final PriceBoard board;
    private final JsonMapper json;
    private final Set<String> knownSymbols;
    private final int maxSubscribedSymbols;

    public PriceStreamHandler(PriceBoard board, JsonMapper json, List<Instrument> instruments, int maxSubscribedSymbols) {
        this.board = board;
        this.json = json;
        this.knownSymbols = Set.copyOf(instruments.stream().map(Instrument::symbol).toList());
        this.maxSubscribedSymbols = maxSubscribedSymbols;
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
        if (!StreamMessages.SUBSCRIBE.equals(request.type()) || request.symbols() == null) {
            close(client, CloseStatus.BAD_DATA.withReason("Expected {\"type\":\"subscribe\",\"symbols\":[...]}"));
            return;
        }
        if (request.symbols().size() > maxSubscribedSymbols) {
            close(client, CloseStatus.POLICY_VIOLATION.withReason("At most " + maxSubscribedSymbols + " symbols"));
            return;
        }

        Set<String> symbols = new LinkedHashSet<>();
        for (String symbol : request.symbols()) {
            if (Instrument.isValidSymbol(symbol) && knownSymbols.contains(symbol)) {
                symbols.add(symbol);
            }
        }
        client.symbols = Set.copyOf(symbols);
        send(client, PricesMessage.snapshot(board.snapshot(symbols)));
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

    private void send(Client client, PricesMessage message) {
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

        private Client(WebSocketSession session) {
            this.session = session;
        }
    }
}

package io.github.arfathabbas.trading.gateway.trading;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.contracts.OrderCommand;
import io.github.arfathabbas.trading.contracts.OrderEvent;
import io.github.arfathabbas.trading.contracts.Topics;
import io.github.arfathabbas.trading.gateway.IntegrationTest;
import io.github.arfathabbas.trading.gateway.prices.PriceBoard;
import io.github.arfathabbas.trading.gateway.security.GuestRateLimiter;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.test.web.servlet.assertj.MvcTestResult;
import org.springframework.web.socket.CloseStatus;
import org.springframework.web.socket.TextMessage;
import org.springframework.web.socket.WebSocketHttpHeaders;
import org.springframework.web.socket.WebSocketSession;
import org.springframework.web.socket.client.standard.StandardWebSocketClient;
import org.springframework.web.socket.handler.TextWebSocketHandler;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/**
 * Guest sessions, the risk check and the order lifecycle against real Kafka and Postgres. The test
 * plays the engine: it reads the commands the gateway sends and sends back the engine's events.
 */
class TradingIntegrationTest extends IntegrationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final long START_CASH = 10_000_000;

    @LocalServerPort
    private int port;

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private PriceBoard board;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private GuestRateLimiter limiter;

    private KafkaProducer<String, String> producer;
    private KafkaConsumer<String, String> commands;
    private String token;
    private String symbol;

    @BeforeEach
    void startSession() {
        producer = new KafkaProducer<>(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()),
                new StringSerializer(), new StringSerializer());
        commands = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "test-engine-" + UUID.randomUUID(),
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer());
        commands.subscribe(List.of(Topics.ORDERS));

        MvcTestResult session = mvc.post().uri("/api/session").exchange();
        assertThat(session).hasStatus(HttpStatus.CREATED);
        token = json(session).get("token").asString();
        symbol = json(get("/api/account")).get("positions").get(0).get("symbol").asString();
    }

    @AfterEach
    void close() {
        producer.close();
        commands.close();
    }

    @Test
    void newGuestStartsWithCashAndFiveHoldings() {
        JsonNode account = json(get("/api/account"));

        assertThat(account.get("cashCents").asLong()).isEqualTo(START_CASH);
        assertThat(account.get("reservedCashCents").asLong()).isZero();
        assertThat(account.get("positions")).hasSize(5);
        assertThat(account.get("positions").get(0).get("quantity").asLong()).isEqualTo(100);
    }

    @Test
    void guestLimitCountsTheVisitorBehindTheProxyNotTheProxy() throws Exception {
        // A real HTTP call (not MockMvc), so it goes through Tomcat, which reads X-Forwarded-For.
        // It comes from 127.0.0.1, which counts as a trusted proxy, like Caddy on the private network
        String visitor = "203.0.113." + (1 + new java.util.Random().nextInt(250));
        int before = limiter.attempts(visitor);
        HttpResponse<String> response = HttpClient.newHttpClient().send(
                HttpRequest.newBuilder(URI.create("http://localhost:" + port + "/api/session"))
                        .header("X-Forwarded-For", visitor)
                        .POST(HttpRequest.BodyPublishers.noBody()).build(),
                HttpResponse.BodyHandlers.ofString());

        assertThat(response.statusCode()).isEqualTo(201);
        assertThat(limiter.attempts(visitor)).isEqualTo(before + 1);
    }

    @Test
    void tradingEndpointsNeedASession() {
        assertThat(mvc.get().uri("/api/account")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.get().uri("/api/orders").header("Authorization", "Bearer not-a-token")).hasStatus(HttpStatus.UNAUTHORIZED);
        assertThat(mvc.post().uri("/api/orders").contentType(MediaType.APPLICATION_JSON).content("{}"))
                .hasStatus(HttpStatus.UNAUTHORIZED);
    }

    @Test
    void limitBuySetsCashAsideAndIsSentToTheEngineOnce() {
        UUID ref = UUID.randomUUID();

        MvcTestResult placed = place(ref, "BUY", "LIMIT", 5_000L, 10);
        assertThat(placed).hasStatus(HttpStatus.ACCEPTED);
        assertThat(json(placed).get("status").asString()).isEqualTo("PENDING");
        assertThat(place(ref, "BUY", "LIMIT", 5_000L, 10)).as("same ref again").hasStatus(HttpStatus.ACCEPTED);

        assertThat(json(get("/api/account")).get("reservedCashCents").asLong()).isEqualTo(50_000);
        List<OrderCommand> sent = commandsFor(ref, 1);
        assertThat(sent).singleElement().satisfies(c -> {
            assertThat(c.action()).isEqualTo(OrderCommand.Action.PLACE);
            assertThat(c.priceCents()).isEqualTo(5_000);
            assertThat(c.quantity()).isEqualTo(10);
            assertThat(c.symbol()).isEqualTo(symbol);
        });
        assertThat(json(get("/api/orders"))).hasSize(1);
    }

    @Test
    void orderThatCostsMoreThanTheAvailableCashIsRefused() {
        MvcTestResult refused = place(UUID.randomUUID(), "BUY", "LIMIT", 100_000L, 101);

        assertThat(refused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(json(refused).get("title").asString()).isEqualTo("Not enough cash");
        assertThat(json(get("/api/account")).get("reservedCashCents").asLong()).isZero();
        assertThat(json(get("/api/orders"))).isEmpty();
    }

    @Test
    void sellingMoreSharesThanHeldIsRefused() {
        MvcTestResult refused = place(UUID.randomUUID(), "SELL", "LIMIT", 100L, 101);

        assertThat(refused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
        assertThat(json(refused).get("detail").asString()).contains("only have 100 available");
    }

    @Test
    void invalidOrdersAreRejectedWithProblemDetails() {
        MvcTestResult missingPrice = place(UUID.randomUUID(), "BUY", "LIMIT", null, 1);
        assertThat(missingPrice).hasStatus(HttpStatus.BAD_REQUEST);
        assertThat(json(missingPrice).get("title").asString()).isEqualTo("Limit price needed");

        assertThat(place(UUID.randomUUID(), "BUY", "LIMIT", 100L, 0)).hasStatus(HttpStatus.BAD_REQUEST);
    }

    @Test
    void fillsPayForSharesAndFreeTheCashSetAside() throws Exception {
        UUID ref = UUID.randomUUID();
        place(ref, "BUY", "LIMIT", 5_000L, 10);
        String account = commandsFor(ref, 1).getFirst().accountId();

        send(OrderEvent.accepted(commandsFor(ref, 1).getFirst(), 10, 1, Instant.now()));
        OrderEvent first = OrderEvent.fill(ref.toString(), account, symbol, 4_900, 4, 1, 101, Instant.now());
        send(first);
        send(first); // delivered twice
        send(OrderEvent.fill(ref.toString(), account, symbol, 5_000, 6, 1, 102, Instant.now()));

        JsonNode order = awaitOrder(ref, "FILLED");
        assertThat(order.get("filledQuantity").asLong()).isEqualTo(10);
        assertThat(order.get("averageFillPriceCents").asLong()).isEqualTo(4_960);
        JsonNode after = json(get("/api/account"));
        assertThat(after.get("cashCents").asLong()).isEqualTo(START_CASH - (4 * 4_900 + 6 * 5_000));
        assertThat(after.get("reservedCashCents").asLong()).isZero();
        assertThat(position(after, symbol).get("quantity").asLong()).isEqualTo(110);
    }

    @Test
    void sellFillHandsOverSharesAndPays() throws Exception {
        JsonNode before = position(json(get("/api/account")), symbol);
        UUID ref = UUID.randomUUID();
        place(ref, "SELL", "LIMIT", 100L, 40);
        assertThat(position(json(get("/api/account")), symbol).get("reservedQuantity").asLong()).isEqualTo(40);
        String account = commandsFor(ref, 1).getFirst().accountId();

        send(OrderEvent.fill(ref.toString(), account, symbol, 150, 40, 1, 201, Instant.now()));

        awaitOrder(ref, "FILLED");
        JsonNode after = json(get("/api/account"));
        assertThat(after.get("cashCents").asLong()).isEqualTo(START_CASH + 40 * 150);
        JsonNode position = position(after, symbol);
        assertThat(position.get("quantity").asLong()).isEqualTo(60);
        assertThat(position.get("reservedQuantity").asLong()).isZero();
        assertThat(position.get("costCents").asLong()).isEqualTo(before.get("costCents").asLong() * 60 / 100);
    }

    @Test
    void cancelIsSentToTheEngineAndTheConfirmationFreesTheCash() throws Exception {
        UUID ref = UUID.randomUUID();
        place(ref, "BUY", "LIMIT", 5_000L, 10);
        OrderCommand placed = commandsFor(ref, 1).getFirst();
        send(OrderEvent.accepted(placed, 10, 1, Instant.now()));
        awaitOrder(ref, "OPEN");

        assertThat(mvc.delete().uri("/api/orders/" + ref).header("Authorization", "Bearer " + token))
                .hasStatus(HttpStatus.ACCEPTED);
        assertThat(commandsFor(ref, 2).getLast().action()).isEqualTo(OrderCommand.Action.CANCEL);
        send(OrderEvent.cancelled(ref.toString(), placed.accountId(), symbol, 10, "Cancelled by user", 1, Instant.now()));

        assertThat(awaitOrder(ref, "CANCELLED").get("reason").asString()).isEqualTo("Cancelled by user");
        assertThat(json(get("/api/account")).get("reservedCashCents").asLong()).isZero();
    }

    @Test
    void anEngineThatAnswersAtOnceFindsTheOrderAlreadyStored() throws Exception {
        UUID ref = UUID.randomUUID();
        CountDownLatch listening = new CountDownLatch(1);
        // The engine runs on its own thread and answers the moment the command arrives, as the real one does
        CompletableFuture<Boolean> storedWhenSent = CompletableFuture.supplyAsync(() -> {
            await().atMost(Duration.ofSeconds(20)).until(() -> {
                commands.poll(Duration.ofMillis(100)).forEach(r -> seen.add(JSON.readValue(r.value(), OrderCommand.class)));
                return !commands.assignment().isEmpty();
            });
            listening.countDown();
            OrderCommand placed = commandsFor(ref, 1).getFirst();
            boolean stored = jdbc.queryForObject("SELECT count(*) FROM orders WHERE ref = ?", Long.class, ref) == 1;
            try {
                send(OrderEvent.accepted(placed, 10, 1, Instant.now()));
            } catch (Exception e) {
                throw new IllegalStateException(e);
            }
            return stored;
        });
        assertThat(listening.await(30, TimeUnit.SECONDS)).isTrue();

        assertThat(place(ref, "BUY", "LIMIT", 5_000L, 10)).hasStatus(HttpStatus.ACCEPTED);

        assertThat(storedWhenSent.get(30, TimeUnit.SECONDS)).as("order committed before the engine saw it").isTrue();
        awaitOrder(ref, "OPEN");
    }

    @Test
    void ordersHeldByAPreviousEngineRunAreCancelledWhenTheEngineRestarts() throws Exception {
        UUID ref = UUID.randomUUID();
        place(ref, "BUY", "LIMIT", 5_000L, 10);
        send(OrderEvent.accepted(commandsFor(ref, 1).getFirst(), 10, 1_000, Instant.now()));
        awaitOrder(ref, "OPEN");

        send(OrderEvent.engineStarted(2_000, Instant.now()));

        assertThat(awaitOrder(ref, "CANCELLED").get("reason").asString()).isEqualTo("The exchange restarted");
        assertThat(json(get("/api/account")).get("reservedCashCents").asLong()).isZero();
    }

    @Test
    void marketBuyIsProtectedFivePercentAboveTheBestOffer() {
        board.apply(new InstrumentPrice(symbol, 1_000, 1, 1, 1, 990, 1_000, Instant.now()));
        UUID ref = UUID.randomUUID();

        assertThat(place(ref, "BUY", "MARKET", null, 10)).hasStatus(HttpStatus.ACCEPTED);

        assertThat(commandsFor(ref, 1).getFirst().priceCents()).isEqualTo(1_050);
        assertThat(json(get("/api/account")).get("reservedCashCents").asLong()).isEqualTo(10_500);
    }

    @Test
    void marketOrderWithoutAnyPriceIsRefused() {
        String quiet = Instruments.all().get(9_999).symbol();
        MvcTestResult refused = mvc.post().uri("/api/orders").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(UUID.randomUUID(), quiet, "BUY", "MARKET", null, 1)).exchange();

        assertThat(refused).hasStatus(HttpStatus.UNPROCESSABLE_CONTENT);
    }

    @Test
    void webSocketWithAValidTokenGetsTheUsersAccountUpdates() throws Exception {
        Recorder ws = connect();
        ws.session.sendMessage(new TextMessage("{\"type\":\"auth\",\"token\":\"" + token + "\"}"));

        assertThat(ws.next("authenticated")).isNotNull();
        JsonNode first = ws.next("account");
        assertThat(first.get("account").get("cashCents").asLong()).isEqualTo(START_CASH);

        place(UUID.randomUUID(), "BUY", "LIMIT", 5_000L, 2);
        JsonNode update = ws.next("account");
        assertThat(update.get("account").get("reservedCashCents").asLong()).isEqualTo(10_000);
        assertThat(update.get("orders")).hasSize(1);
        ws.session.close();
    }

    @Test
    void webSocketWithABadTokenIsClosed() throws Exception {
        Recorder ws = connect();
        ws.session.sendMessage(new TextMessage("{\"type\":\"auth\",\"token\":\"forged\"}"));

        assertThat(ws.closed.get(10, TimeUnit.SECONDS).getCode()).isEqualTo(CloseStatus.POLICY_VIOLATION.getCode());
    }

    private MvcTestResult get(String path) {
        MvcTestResult result = mvc.get().uri(path).header("Authorization", "Bearer " + token).exchange();
        assertThat(result).hasStatusOk();
        return result;
    }

    private MvcTestResult place(UUID ref, String side, String type, Long price, long quantity) {
        return mvc.post().uri("/api/orders").header("Authorization", "Bearer " + token)
                .contentType(MediaType.APPLICATION_JSON)
                .content(body(ref, symbol, side, type, price, quantity)).exchange();
    }

    private static String body(UUID ref, String symbol, String side, String type, Long price, long quantity) {
        Map<String, Object> body = new java.util.LinkedHashMap<>();
        body.put("orderRef", ref);
        body.put("symbol", symbol);
        body.put("side", side);
        body.put("type", type);
        body.put("quantity", quantity);
        if (price != null) {
            body.put("priceCents", price);
        }
        return JSON.writeValueAsString(body);
    }

    private List<OrderCommand> commandsFor(UUID ref, int count) {
        List<OrderCommand> found = new ArrayList<>(seen.stream().filter(c -> c.orderRef().equals(ref.toString())).toList());
        await().atMost(Duration.ofSeconds(20)).until(() -> {
            commands.poll(Duration.ofMillis(200)).forEach(r -> {
                OrderCommand command = JSON.readValue(r.value(), OrderCommand.class);
                seen.add(command);
                if (command.orderRef().equals(ref.toString())) {
                    found.add(command);
                }
            });
            return found.size() >= count;
        });
        return found;
    }

    private final List<OrderCommand> seen = new ArrayList<>();

    private void send(OrderEvent event) throws Exception {
        String key = event.accountId() == null ? "engine" : event.accountId();
        producer.send(new ProducerRecord<>(Topics.ORDER_EVENTS, key, JSON.writeValueAsString(event))).get();
    }

    private JsonNode awaitOrder(UUID ref, String status) {
        return await().atMost(Duration.ofSeconds(20)).until(() -> {
            for (JsonNode order : json(get("/api/orders"))) {
                if (order.get("orderRef").asString().equals(ref.toString()) && order.get("status").asString().equals(status)) {
                    return order;
                }
            }
            return null;
        }, java.util.Objects::nonNull);
    }

    private static JsonNode position(JsonNode account, String symbol) {
        for (JsonNode position : account.get("positions")) {
            if (position.get("symbol").asString().equals(symbol)) {
                return position;
            }
        }
        throw new AssertionError("no position in " + symbol);
    }

    private static JsonNode json(MvcTestResult result) {
        try {
            return JSON.readTree(result.getResponse().getContentAsString());
        } catch (java.io.UnsupportedEncodingException e) {
            throw new IllegalStateException(e);
        }
    }

    private Recorder connect() throws Exception {
        Recorder recorder = new Recorder();
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.setOrigin("http://localhost:4200");
        recorder.session = new StandardWebSocketClient()
                .execute(recorder, headers, URI.create("ws://localhost:" + port + "/ws/prices"))
                .get(10, TimeUnit.SECONDS);
        return recorder;
    }

    private static final class Recorder extends TextWebSocketHandler {
        private final BlockingQueue<JsonNode> messages = new LinkedBlockingQueue<>();
        private final CompletableFuture<CloseStatus> closed = new CompletableFuture<>();
        private WebSocketSession session;

        @Override
        protected void handleTextMessage(WebSocketSession session, TextMessage message) {
            messages.add(JSON.readTree(message.getPayload()));
        }

        @Override
        public void afterConnectionClosed(WebSocketSession session, CloseStatus status) {
            closed.complete(status);
        }

        JsonNode next(String type) throws InterruptedException {
            long deadline = System.currentTimeMillis() + 20_000;
            while (System.currentTimeMillis() < deadline) {
                JsonNode message = messages.poll(500, TimeUnit.MILLISECONDS);
                if (message != null && type.equals(message.get("type").asString())) {
                    return message;
                }
            }
            throw new AssertionError("no '" + type + "' message within 20 s");
        }
    }
}

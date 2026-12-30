package io.github.arfathabbas.trading.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.awaitility.Awaitility.await;

import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.contracts.PriceBatch;
import io.github.arfathabbas.trading.contracts.TradeEvent;
import io.github.arfathabbas.trading.contracts.Topics;
import io.github.arfathabbas.trading.gateway.prices.PriceBoard;
import io.github.arfathabbas.trading.gateway.prices.RedisPriceStore;
import java.net.URI;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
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
 * End-to-end checks for the gateway against real Kafka, Redis and Postgres: price batches reach
 * subscribed WebSocket clients and Redis, trades land in Postgres with correct candles, and bad
 * input is refused.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "gateway.heartbeat-interval=300ms")
@AutoConfigureMockMvc
@Import(TestContainersConfig.class)
class GatewayServiceApplicationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SYMBOL = Instruments.all().getFirst().symbol();
    private static final String OTHER = Instruments.all().get(1).symbol();

    @LocalServerPort
    private int port;

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private StringRedisTemplate redis;

    @Autowired
    private JdbcTemplate jdbc;

    @Autowired
    private RedisPriceStore store;

    @Autowired
    private PriceBoard board;

    private KafkaProducer<String, String> producer;

    @BeforeEach
    void createProducer() {
        producer = new KafkaProducer<>(Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()),
                new StringSerializer(), new StringSerializer());
    }

    @AfterEach
    void closeProducer() {
        producer.close();
    }

    @Test
    void healthEndpointReportsUp() {
        assertThat(mvc.get().uri("/actuator/health"))
                .hasStatusOk()
                .bodyJson()
                .extractingPath("$.status")
                .isEqualTo("UP");
    }

    @Test
    void instrumentsEndpointListsAllTenThousandInstruments() {
        var response = assertThat(mvc.get().uri("/api/instruments")).hasStatusOk().bodyJson();
        response.extractingPath("$.length()").isEqualTo(10_000);
        response.extractingPath("$[0].symbol").isEqualTo(SYMBOL);
    }

    @Test
    void priceBatchReachesSubscribedBrowserAndRedis() throws Exception {
        RecordingClient client = connect("http://localhost:4200");
        client.send("{\"type\":\"subscribe\",\"symbols\":[\"" + SYMBOL + "\",\"UNKNOWN\",\"bad symbol\"]}");
        assertThat(client.nextMessageOfType("snapshot")).isNotNull();

        InstrumentPrice price = new InstrumentPrice(SYMBOL, 10_250, 7, 700, 12, 10_240, 10_260, Instant.now());
        InstrumentPrice unwatched = new InstrumentPrice(OTHER, 500, 1, 1, 1, 499, 501, Instant.now());
        PriceBatch batch = new PriceBatch(0, 1, false, List.of(price, unwatched));

        // The listener only reads new batches, so keep sending until it has joined and the update arrives
        JsonNode update = await().atMost(Duration.ofSeconds(30)).pollInterval(Duration.ofMillis(500)).until(() -> {
            send(Topics.PRICES, "shard-0", batch);
            return client.pollMessageOfType("updates", 400);
        }, java.util.Objects::nonNull);

        JsonNode row = update.get("prices").get(0);
        assertThat(update.get("prices")).as("only the watched symbol is sent").hasSize(1);
        assertThat(row.get("symbol").asString()).isEqualTo(SYMBOL);
        assertThat(row.get("lastPriceCents").asLong()).isEqualTo(10_250);
        assertThat(row.get("bestBidCents").asLong()).isEqualTo(10_240);
        assertThat(row.get("volume").asLong()).isEqualTo(700);
        await().atMost(Duration.ofSeconds(5)).untilAsserted(() ->
                assertThat(redis.opsForValue().get("price:" + SYMBOL)).contains("\"lastPriceCents\":10250"));
        client.session.close();
    }

    @Test
    void tradesAreStoredOnceWithOneMinuteCandles() throws Exception {
        String symbol = Instruments.all().get(2).symbol();
        Instant minute = Instant.parse("2026-12-30T10:15:00Z");
        List<TradeEvent> trades = List.of(
                new TradeEvent(symbol, 7, 1, 1_000, 10, minute.plusSeconds(1)),
                new TradeEvent(symbol, 7, 2, 1_050, 5, minute.plusSeconds(20)),
                new TradeEvent(symbol, 7, 3, 990, 3, minute.plusSeconds(40)),
                new TradeEvent(symbol, 7, 4, 1_010, 2, minute.plusSeconds(59)),
                new TradeEvent(symbol, 7, 5, 1_020, 4, minute.plusSeconds(61)));
        for (TradeEvent trade : trades) {
            send(Topics.TRADES, symbol, trade);
        }
        // Kafka may deliver a trade twice; send two again to prove they are not counted twice
        send(Topics.TRADES, symbol, trades.get(1));
        send(Topics.TRADES, symbol, trades.get(4));

        await().atMost(Duration.ofSeconds(30)).until(() ->
                jdbc.queryForObject("SELECT count(*) FROM trades WHERE symbol = ?", Long.class, symbol) == 5
                        && jdbc.queryForObject("SELECT count(*) FROM candles_1m WHERE symbol = ?", Long.class, symbol) == 2);
        Thread.sleep(1_000); // let any duplicate deliveries finish

        Map<String, Object> first = jdbc.queryForMap(
                "SELECT * FROM candles_1m WHERE symbol = ? ORDER BY minute LIMIT 1", symbol);
        assertThat(first).containsEntry("open_cents", 1_000L).containsEntry("high_cents", 1_050L)
                .containsEntry("low_cents", 990L).containsEntry("close_cents", 1_010L)
                .containsEntry("volume", 20L).containsEntry("trade_count", 4);
        Map<String, Object> second = jdbc.queryForMap(
                "SELECT * FROM candles_1m WHERE symbol = ? ORDER BY minute DESC LIMIT 1", symbol);
        assertThat(second).containsEntry("open_cents", 1_020L).containsEntry("close_cents", 1_020L)
                .containsEntry("volume", 4L).containsEntry("trade_count", 1);
        assertThat(jdbc.queryForObject("SELECT count(*) FROM trades WHERE symbol = ?", Long.class, symbol)).isEqualTo(5);
    }

    @Test
    void sameTradeIdFromANewEngineRunIsStoredSeparately() throws Exception {
        String symbol = Instruments.all().get(3).symbol();
        Instant at = Instant.parse("2026-12-30T11:00:00Z");
        send(Topics.TRADES, symbol, new TradeEvent(symbol, 100, 1, 1_000, 1, at));
        send(Topics.TRADES, symbol, new TradeEvent(symbol, 200, 1, 1_000, 1, at));

        await().atMost(Duration.ofSeconds(30)).until(() ->
                jdbc.queryForObject("SELECT count(*) FROM trades WHERE symbol = ?", Long.class, symbol) == 2);
    }

    @Test
    void unreadableSavedPricesAreSkippedNotFatal() {
        String symbol = Instruments.all().get(4).symbol();
        redis.opsForValue().set("price:" + Instruments.all().get(5).symbol(), "{\"old\":\"format\",\"lastPriceCents\":null}");
        redis.opsForValue().set("price:" + symbol, JSON.writeValueAsString(
                new InstrumentPrice(symbol, 123, 1, 1, 1, 122, 124, Instant.now())));

        assertThat(store.loadAll(List.of(symbol, Instruments.all().get(5).symbol())))
                .extracting(InstrumentPrice::symbol).containsExactly(symbol);
    }

    @Test
    void priceSummaryListsEveryInstrumentInInstrumentOrder() {
        int index = 6;
        String symbol = Instruments.all().get(index).symbol();
        board.apply(new InstrumentPrice(symbol, 4_321, 1, 900, 3, 4_320, 4_322, Instant.now()));

        var response = assertThat(mvc.get().uri("/api/prices/summary")).hasStatusOk().bodyJson();
        response.extractingPath("$.lastPriceCents.length()").isEqualTo(10_000);
        response.extractingPath("$.lastPriceCents[" + index + "]").isEqualTo(4_321);
        response.extractingPath("$.bestBidCents[" + index + "]").isEqualTo(4_320);
        response.extractingPath("$.bestAskCents[" + index + "]").isEqualTo(4_322);
        response.extractingPath("$.volume[" + index + "]").isEqualTo(900);
    }

    @Test
    void connectedBrowsersGetHeartbeats() throws Exception {
        RecordingClient client = connect("http://localhost:4200");

        assertThat(client.nextMessageOfType("heartbeat")).isNotNull();
        client.session.close();
    }

    @Test
    void invalidMessageClosesTheConnection() throws Exception {
        RecordingClient client = connect("http://localhost:4200");

        client.send("{\"type\":\"delete-everything\"}");

        CloseStatus status = client.closed.get(10, TimeUnit.SECONDS);
        assertThat(status.getCode()).isEqualTo(CloseStatus.BAD_DATA.getCode());
    }

    @Test
    void browserFromAnotherSiteIsRefused() {
        assertThatThrownBy(() -> connect("https://evil.example")).hasRootCauseMessage(
                "The HTTP response from the server [403] did not permit the HTTP upgrade to WebSocket");
    }

    private RecordingClient connect(String origin) throws Exception {
        RecordingClient client = new RecordingClient();
        WebSocketHttpHeaders headers = new WebSocketHttpHeaders();
        headers.setOrigin(origin);
        client.session = new StandardWebSocketClient()
                .execute(client, headers, URI.create("ws://localhost:" + port + "/ws/prices"))
                .get(10, TimeUnit.SECONDS);
        return client;
    }

    private void send(String topic, String key, Object value) throws Exception {
        producer.send(new ProducerRecord<>(topic, key, JSON.writeValueAsString(value))).get();
    }

    private static final class RecordingClient extends TextWebSocketHandler {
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

        void send(String text) throws Exception {
            session.sendMessage(new TextMessage(text));
        }

        JsonNode nextMessageOfType(String type) throws InterruptedException {
            JsonNode message = pollMessageOfType(type, 30_000);
            assertThat(message).as("'%s' message within 30 s", type).isNotNull();
            return message;
        }

        /** Next message of the type within the wait, skipping others; null if none arrives. */
        JsonNode pollMessageOfType(String type, long waitMillis) throws InterruptedException {
            long deadline = System.currentTimeMillis() + waitMillis;
            while (true) {
                long left = deadline - System.currentTimeMillis();
                JsonNode message = left > 0 ? messages.poll(left, TimeUnit.MILLISECONDS) : null;
                if (message == null || type.equals(message.get("type").asString())) {
                    return message;
                }
            }
        }
    }
}

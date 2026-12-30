package io.github.arfathabbas.trading.gateway;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.contracts.TradeEvent;
import io.github.arfathabbas.trading.contracts.Topics;
import java.net.URI;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.BlockingQueue;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.test.web.server.LocalServerPort;
import org.springframework.context.annotation.Import;
import org.springframework.data.redis.core.StringRedisTemplate;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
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
 * Walking-skeleton check for the gateway: a trade on Kafka reaches a subscribed WebSocket client
 * and is saved in Redis. Uses real Kafka and Redis containers.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = "spring.kafka.consumer.auto-offset-reset=earliest")
@AutoConfigureMockMvc
@Import(TestContainersConfig.class)
class GatewayServiceApplicationTest {

    private static final JsonMapper JSON = JsonMapper.builder().build();
    private static final String SYMBOL = Instruments.all().getFirst().symbol();

    @LocalServerPort
    private int port;

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private KafkaContainer kafka;

    @Autowired
    private StringRedisTemplate redis;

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
    void tradeOnKafkaReachesSubscribedBrowserAndRedis() throws Exception {
        RecordingClient client = connect("http://localhost:4200");
        client.send("{\"type\":\"subscribe\",\"symbols\":[\"" + SYMBOL + "\",\"UNKNOWN\",\"bad symbol\"]}");
        assertThat(client.nextMessage().get("type").asString()).isEqualTo("snapshot");

        publish(new TradeEvent(SYMBOL, 1, 10_250, 7, Instant.parse("2026-12-30T10:00:00Z")));

        JsonNode update = client.nextMessageOfType("updates");
        JsonNode row = update.get("prices").get(0);
        assertThat(row.get("symbol").asString()).isEqualTo(SYMBOL);
        assertThat(row.get("lastPriceCents").asLong()).isEqualTo(10_250);
        assertThat(row.get("lastQuantity").asLong()).isEqualTo(7);
        assertThat(update.get("prices")).hasSize(1);

        assertThat(redis.opsForValue().get("price:" + SYMBOL)).contains("\"lastPriceCents\":10250");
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

    private void publish(TradeEvent trade) throws Exception {
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()),
                new StringSerializer(), new StringSerializer())) {
            producer.send(new ProducerRecord<>(Topics.TRADES, trade.symbol(), JSON.writeValueAsString(trade))).get();
        }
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

        JsonNode nextMessage() throws InterruptedException {
            JsonNode message = messages.poll(30, TimeUnit.SECONDS);
            assertThat(message).as("message within 30 s").isNotNull();
            return message;
        }

        JsonNode nextMessageOfType(String type) throws InterruptedException {
            while (true) {
                JsonNode message = nextMessage();
                if (type.equals(message.get("type").asString())) {
                    return message;
                }
            }
        }
    }
}

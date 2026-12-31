package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.contracts.OrderCommand;
import io.github.arfathabbas.trading.contracts.OrderSide;
import io.github.arfathabbas.trading.contracts.OrderType;
import io.github.arfathabbas.trading.contracts.Topics;
import org.apache.kafka.clients.producer.KafkaProducer;
import org.apache.kafka.clients.producer.ProducerConfig;
import org.apache.kafka.clients.producer.ProducerRecord;
import org.apache.kafka.common.serialization.StringSerializer;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.Collectors;
import org.apache.kafka.clients.admin.Admin;
import org.apache.kafka.clients.admin.AdminClientConfig;
import org.apache.kafka.clients.admin.Config;
import org.apache.kafka.clients.consumer.ConsumerConfig;
import org.apache.kafka.common.config.ConfigResource;
import org.apache.kafka.common.config.TopicConfig;
import org.apache.kafka.clients.consumer.ConsumerRecord;
import org.apache.kafka.clients.consumer.KafkaConsumer;
import org.apache.kafka.common.serialization.StringDeserializer;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.test.web.servlet.assertj.MockMvcTester;
import org.testcontainers.kafka.KafkaContainer;
import tools.jackson.databind.JsonNode;
import tools.jackson.databind.json.JsonMapper;

/** Starts the engine against a real Kafka and checks the bot's trades arrive on the topic as JSON. */
@SpringBootTest(properties = {"engine.shards=2", "engine.bots.orders-per-second=2000"})
@AutoConfigureMockMvc
@Import(TestContainersConfig.class)
class EngineServiceApplicationTest {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private KafkaContainer kafka;

    @Test
    void tradesTopicKeepsOnlyRecentData() throws Exception {
        try (Admin admin = Admin.create(Map.of(AdminClientConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()))) {
            ConfigResource topic = new ConfigResource(ConfigResource.Type.TOPIC, Topics.TRADES);
            Config config = admin.describeConfigs(List.of(topic)).all().get().get(topic);

            assertThat(config.get(TopicConfig.RETENTION_MS_CONFIG).value()).isEqualTo("3600000");
            assertThat(config.get(TopicConfig.RETENTION_BYTES_CONFIG).value()).isEqualTo("268435456");
        }
    }

    @Test
    void conflatedPriceBatchesArePublishedPerShard() {
        List<ConsumerRecord<String, String>> received = consume(Topics.PRICES, "prices-test", 1);

        ConsumerRecord<String, String> first = received.getFirst();
        assertThat(first.key()).isIn("shard-0", "shard-1");
        JsonNode json = JsonMapper.builder().build().readTree(first.value());
        assertThat(json.get("full").asBoolean()).as("each shard starts with a full refresh").isTrue();
        assertThat(json.get("prices")).hasSize(1_000);
        assertThat(json.get("prices").get(0).get("bestBidCents").asLong()).isPositive();
    }

    @Test
    void userOrderFromKafkaIsFilledAndReportedBack() throws Exception {
        Instrument instrument = Instruments.all().get(10);
        OrderCommand order = OrderCommand.place("ref-1", "acc-1", instrument.symbol(), OrderSide.BUY, OrderType.MARKET,
                instrument.startPriceCents() * 2, 5, java.time.Instant.now());
        try (KafkaProducer<String, String> producer = new KafkaProducer<>(
                Map.of(ProducerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers()),
                new StringSerializer(), new StringSerializer())) {
            producer.send(new ProducerRecord<>(Topics.ORDERS, instrument.symbol(),
                    JsonMapper.builder().build().writeValueAsString(order))).get();
        }

        List<JsonNode> events = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "order-events-test",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(Topics.ORDER_EVENTS));
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                consumer.poll(Duration.ofMillis(200)).forEach(r -> events.add(JsonMapper.builder().build().readTree(r.value())));
                return events.stream().filter(e -> "FILL".equals(e.get("kind").asString()))
                        .mapToLong(e -> e.get("quantity").asLong()).sum() == 5;
            });
        }

        assertThat(events).anySatisfy(e -> assertThat(e.get("kind").asString()).isEqualTo("ENGINE_STARTED"));
        assertThat(events).anySatisfy(e -> {
            assertThat(e.get("kind").asString()).isEqualTo("ACCEPTED");
            assertThat(e.get("orderRef").asString()).isEqualTo("ref-1");
        });
    }

    @Test
    void orderBookTopsArePublishedPerShard() {
        ConsumerRecord<String, String> first = consume(Topics.DEPTH, "depth-test", 1).getFirst();

        JsonNode json = JsonMapper.builder().build().readTree(first.value());
        assertThat(json.get("full").asBoolean()).isTrue();
        assertThat(json.get("books")).hasSize(500);
        assertThat(json.get("books").get(0).get("asks").get(0).get("quantity").asLong()).isPositive();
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
    void botTradesArePublishedToKafkaAsPlainJson() {
        List<ConsumerRecord<String, String>> received = consume(Topics.TRADES, "engine-test", 1);

        ConsumerRecord<String, String> first = received.getFirst();
        Set<String> symbols = Instruments.all().stream().map(Instrument::symbol).collect(Collectors.toSet());
        assertThat(first.key()).isIn(symbols);
        assertThat(first.headers().headers("__TypeId__")).isEmpty();

        JsonNode json = JsonMapper.builder().build().readTree(first.value());
        assertThat(json.get("symbol").asString()).isEqualTo(first.key());
        assertThat(json.get("tradeId").asLong()).isPositive();
        assertThat(json.get("priceCents").asLong()).isPositive();
        assertThat(json.get("quantity").asLong()).isPositive();
        assertThat(json.get("executedAt").asString()).isNotBlank();
        assertThat(json.get("runId").asLong()).isPositive();
    }

    private List<ConsumerRecord<String, String>> consume(String topic, String group, int atLeast) {
        List<ConsumerRecord<String, String>> received = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, group,
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(topic));
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                consumer.poll(Duration.ofMillis(200)).forEach(received::add);
                return received.size() >= atLeast;
            });
        }
        return received;
    }
}

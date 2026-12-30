package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;
import static org.awaitility.Awaitility.await;

import io.github.arfathabbas.trading.contracts.Topics;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import org.apache.kafka.clients.consumer.ConsumerConfig;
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
@SpringBootTest(properties = "engine.bot.interval=20ms")
@AutoConfigureMockMvc
@Import(TestContainersConfig.class)
class EngineServiceApplicationTest {

    @Autowired
    private MockMvcTester mvc;

    @Autowired
    private KafkaContainer kafka;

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
        List<ConsumerRecord<String, String>> received = new ArrayList<>();
        try (KafkaConsumer<String, String> consumer = new KafkaConsumer<>(Map.of(
                ConsumerConfig.BOOTSTRAP_SERVERS_CONFIG, kafka.getBootstrapServers(),
                ConsumerConfig.GROUP_ID_CONFIG, "engine-test",
                ConsumerConfig.AUTO_OFFSET_RESET_CONFIG, "earliest"),
                new StringDeserializer(), new StringDeserializer())) {
            consumer.subscribe(List.of(Topics.TRADES));
            await().atMost(Duration.ofSeconds(30)).until(() -> {
                consumer.poll(Duration.ofMillis(200)).forEach(received::add);
                return !received.isEmpty();
            });
        }

        ConsumerRecord<String, String> first = received.getFirst();
        assertThat(first.key()).isEqualTo("NOVA");
        assertThat(first.headers().headers("__TypeId__")).isEmpty();

        JsonNode json = JsonMapper.builder().build().readTree(first.value());
        assertThat(json.get("symbol").asString()).isEqualTo("NOVA");
        assertThat(json.get("tradeId").asLong()).isPositive();
        assertThat(json.get("priceCents").asLong()).isPositive();
        assertThat(json.get("quantity").asLong()).isPositive();
        assertThat(json.get("executedAt").asString()).isNotBlank();
    }
}

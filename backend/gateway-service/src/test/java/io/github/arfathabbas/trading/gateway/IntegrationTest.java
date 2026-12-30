package io.github.arfathabbas.trading.gateway;

import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;

/**
 * Common setup for gateway integration tests: the whole app on a random port with real Kafka,
 * Redis and Postgres containers. Every test class extends this with no extra configuration, so
 * Spring reuses one application context (and one set of containers) for all of them.
 */
@SpringBootTest(
        webEnvironment = SpringBootTest.WebEnvironment.RANDOM_PORT,
        properties = {
            "gateway.heartbeat-interval=300ms",
            // every test starts its own guest session from the same address
            "gateway.guests.per-address-per-hour=1000"
        })
@AutoConfigureMockMvc
@Import(TestContainersConfig.class)
public abstract class IntegrationTest {
}

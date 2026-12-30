package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.contracts.TradeEvent;
import io.github.arfathabbas.trading.contracts.Topics;
import java.time.Clock;
import java.util.Random;
import org.apache.kafka.clients.admin.NewTopic;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.kafka.config.TopicBuilder;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.scheduling.annotation.EnableScheduling;

@Configuration(proxyBeanMethods = false)
class EngineConfig {

    @Bean
    Clock clock() {
        return Clock.systemUTC();
    }

    @Bean
    NewTopic tradesTopic() {
        return TopicBuilder.name(Topics.TRADES).partitions(3).replicas(1).build();
    }

    @Bean
    TradePublisher tradePublisher(KafkaTemplate<String, TradeEvent> kafka) {
        return new KafkaTradePublisher(kafka);
    }

    @Bean
    MatchingEngine matchingEngine(TradePublisher publisher, Clock clock) {
        return new MatchingEngine(Instruments.all(), publisher, clock);
    }

    /** The bot runs unless {@code engine.bot.enabled=false}; the seed makes its orders repeatable. */
    @Configuration(proxyBeanMethods = false)
    @EnableScheduling
    @ConditionalOnProperty(name = "engine.bot.enabled", havingValue = "true", matchIfMissing = true)
    static class BotConfig {

        @Bean
        SimpleBot simpleBot(MatchingEngine engine, BotProperties properties) {
            return new SimpleBot(engine, Instruments.all(), new Random(properties.seed()));
        }
    }
}

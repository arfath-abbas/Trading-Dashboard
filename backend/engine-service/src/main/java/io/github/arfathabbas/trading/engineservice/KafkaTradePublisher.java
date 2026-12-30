package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.TradeEvent;
import io.github.arfathabbas.trading.contracts.Topics;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * Publishes trades to the {@link Topics#TRADES} topic, keyed by symbol so each symbol's trades
 * stay in order. Sending is asynchronous; failures are logged, not retried by the engine.
 */
public class KafkaTradePublisher implements TradePublisher {

    private static final Logger log = LoggerFactory.getLogger(KafkaTradePublisher.class);

    private final KafkaTemplate<String, TradeEvent> kafka;

    public KafkaTradePublisher(KafkaTemplate<String, TradeEvent> kafka) {
        this.kafka = kafka;
    }

    @Override
    public void publish(TradeEvent trade) {
        kafka.send(Topics.TRADES, trade.symbol(), trade).whenComplete((result, error) -> {
            if (error != null) {
                log.warn("Could not publish trade {} #{}", trade.symbol(), trade.tradeId(), error);
            }
        });
    }
}

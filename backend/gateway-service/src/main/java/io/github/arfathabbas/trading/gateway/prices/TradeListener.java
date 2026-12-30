package io.github.arfathabbas.trading.gateway.prices;

import io.github.arfathabbas.trading.contracts.TradeEvent;
import io.github.arfathabbas.trading.contracts.Topics;
import org.springframework.kafka.annotation.KafkaListener;

/** Feeds every trade from Kafka into the {@link PriceBoard}. */
public class TradeListener {

    private final PriceBoard board;

    public TradeListener(PriceBoard board) {
        this.board = board;
    }

    @KafkaListener(topics = Topics.TRADES, groupId = "${gateway.kafka.group-id}")
    public void onTrade(TradeEvent trade) {
        board.apply(trade);
    }
}

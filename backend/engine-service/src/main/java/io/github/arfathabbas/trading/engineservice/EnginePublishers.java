package io.github.arfathabbas.trading.engineservice;

/** Everything the engine sends out: trades, conflated prices, order book tops and users' order events. */
public record EnginePublishers(TradePublisher trades, PricePublisher prices, DepthPublisher depth,
        OrderEventPublisher orderEvents) {

    /** Publishers that drop everything, for tests that don't look at some outputs. */
    public static EnginePublishers discarding() {
        return new EnginePublishers(trade -> { }, batch -> { }, batch -> { }, event -> { });
    }
}

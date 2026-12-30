package io.github.arfathabbas.trading.contracts;

/** Kafka topic names shared by the engine and the gateway. */
public final class Topics {

    /** Trades made by the engine ({@link TradeEvent}), keyed by symbol. */
    public static final String TRADES = "trades";

    private Topics() {
    }
}

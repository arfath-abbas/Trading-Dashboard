package io.github.arfathabbas.trading.contracts;

/** Kafka topic names shared by the engine and the gateway. */
public final class Topics {

    /** Every trade made by the engine ({@link TradeEvent}), keyed by symbol. Read by the history writer. */
    public static final String TRADES = "trades";

    /** Batches of changed prices ({@link PriceBatch}), keyed by shard. Read for live prices (#34). */
    public static final String PRICES = "prices";

    private Topics() {
    }
}

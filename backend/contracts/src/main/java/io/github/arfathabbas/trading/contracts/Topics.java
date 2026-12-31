package io.github.arfathabbas.trading.contracts;

/** Kafka topic names shared by the engine and the gateway. */
public final class Topics {

    /** Every trade made by the engine ({@link TradeEvent}), keyed by symbol. Read by the history writer. */
    public static final String TRADES = "trades";

    /** Batches of changed prices ({@link PriceBatch}), keyed by shard. Read for live prices (#34). */
    public static final String PRICES = "prices";

    /** Tops of order books that changed ({@link DepthBatch}), keyed by shard (#40). */
    public static final String DEPTH = "depth";

    /** Users' orders and cancels ({@link OrderCommand}), gateway to engine, keyed by symbol (#37). */
    public static final String ORDERS = "orders";

    /** What happened to users' orders ({@link OrderEvent}), engine to gateway, keyed by account (#37). */
    public static final String ORDER_EVENTS = "order-events";

    private Topics() {
    }
}

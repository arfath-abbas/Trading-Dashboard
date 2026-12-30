package io.github.arfathabbas.trading.benchmarks;

import io.github.arfathabbas.trading.engine.OrderBook;
import io.github.arfathabbas.trading.engine.Side;
import io.github.arfathabbas.trading.engine.Trade;
import java.util.Random;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Level;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.Warmup;
import org.openjdk.jmh.infra.Blackhole;

/**
 * How many orders per second one {@link OrderBook} handles on one thread, with a realistic mix:
 * 45% limit orders near the middle price, 45% cancels of the oldest waiting order, 10% small
 * market orders. Real markets cancel most of their orders, so a high cancel share is normal.
 * A cancel step only cancels while the book holds more than {@link #WAITING_TARGET} orders (else it
 * places a limit order), so the book stays at about that size instead of draining to empty.
 *
 * <p>All random choices are made up front from a fixed seed, so the benchmark measures the book,
 * not the random number generator, and every run sees the same orders.
 *
 * <p>Run: {@code java -jar engine-benchmarks/target/benchmarks.jar} (add {@code -prof gc} to see
 * memory allocated per order).
 */
@State(Scope.Thread)
@BenchmarkMode(Mode.Throughput)
@OutputTimeUnit(TimeUnit.SECONDS)
@Warmup(iterations = 3, time = 2)
@Measurement(iterations = 5, time = 2)
@Fork(1)
public class OrderBookBenchmark {

    private static final int OPERATIONS = 1 << 16;
    private static final int MASK = OPERATIONS - 1;
    private static final long MID_PRICE = 10_000;
    private static final int PRICE_SPREAD = 20;
    private static final int WAITING_TARGET = 1_000;

    private static final byte LIMIT = 0;
    private static final byte CANCEL = 1;
    private static final byte MARKET = 2;

    private final byte[] kinds = new byte[OPERATIONS];
    private final Side[] sides = new Side[OPERATIONS];
    private final long[] prices = new long[OPERATIONS];
    private final long[] quantities = new long[OPERATIONS];

    private OrderBook book;
    private Blackhole sink;
    /** Ids of placed orders, oldest first, as a ring buffer; cancels take from the front. */
    private long[] placed;
    private int placedHead;
    private int placedTail;
    private long nextOrderId;
    private int cursor;

    @Setup(Level.Trial)
    public void generateOrders() {
        Random random = new Random(2026);
        for (int i = 0; i < OPERATIONS; i++) {
            int roll = random.nextInt(100);
            kinds[i] = roll < 45 ? LIMIT : roll < 90 ? CANCEL : MARKET;
            sides[i] = random.nextBoolean() ? Side.BUY : Side.SELL;
            // Buys a little below the middle, sells a little above, with overlap so some cross
            long offset = random.nextInt(PRICE_SPREAD) - PRICE_SPREAD / 4;
            prices[i] = sides[i] == Side.BUY ? MID_PRICE - offset : MID_PRICE + offset;
            quantities[i] = 1 + random.nextInt(kinds[i] == MARKET ? 20 : 100);
        }
    }

    @Setup(Level.Iteration)
    public void fillBook(Blackhole blackhole) {
        sink = blackhole;
        book = new OrderBook("BENCH", this::onTrade);
        placed = new long[1 << 20];
        placedHead = 0;
        placedTail = 0;
        nextOrderId = 1;
        cursor = 0;
        Random random = new Random(7);
        for (int i = 0; i < WAITING_TARGET; i++) {
            Side side = i % 2 == 0 ? Side.BUY : Side.SELL;
            long offset = 1 + random.nextInt(PRICE_SPREAD);
            long price = side == Side.BUY ? MID_PRICE - offset : MID_PRICE + offset;
            place(side, price, 1 + random.nextInt(100));
        }
    }

    @Benchmark
    public long mixedOrderFlow() {
        int i = cursor;
        cursor = (i + 1) & MASK;
        return switch (kinds[i]) {
            case LIMIT -> place(sides[i], prices[i], quantities[i]);
            // Cancel only while the book is above its target size, else place; keeps the book steady
            case CANCEL -> book.orderCount() > WAITING_TARGET ? cancelOldest() : place(sides[i], prices[i], quantities[i]);
            default -> book.submitMarket(nextOrderId++, sides[i], quantities[i]);
        };
    }

    private long place(Side side, long price, long quantity) {
        long id = nextOrderId++;
        long resting = book.submitLimit(id, side, price, quantity);
        if (resting > 0) {
            placed[placedTail] = id;
            placedTail = (placedTail + 1) & (placed.length - 1);
        }
        return resting;
    }

    private long cancelOldest() {
        if (placedHead == placedTail) {
            return 0;
        }
        long id = placed[placedHead];
        placedHead = (placedHead + 1) & (placed.length - 1);
        return book.cancel(id) ? 1 : 0;
    }

    private void onTrade(Trade trade) {
        sink.consume(trade);
    }
}

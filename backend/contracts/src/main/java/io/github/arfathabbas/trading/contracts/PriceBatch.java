package io.github.arfathabbas.trading.contracts;

import java.util.List;

/**
 * The instruments whose price or best offers changed in one engine shard since its previous batch
 * (#34), published to {@link Topics#PRICES} about every 100 ms. If an instrument traded five times
 * in between, only its latest state is in the batch. Every so often a shard sends all its
 * instruments, so a newly started reader fills in quiet ones too.
 *
 * @param shard     engine shard that sent it (also the Kafka key, so a shard's batches stay in order)
 * @param sequence  batch number within the shard and run, starting at 1
 * @param full      true if the batch holds all of the shard's instruments, not just changes
 * @param prices    at most {@link #MAX_PRICES} rows; large changes are split over several batches
 */
public record PriceBatch(int shard, long sequence, boolean full, List<InstrumentPrice> prices) {

    /** Keeps each Kafka message well under Kafka's default 1 MB limit. */
    public static final int MAX_PRICES = 1_000;
}

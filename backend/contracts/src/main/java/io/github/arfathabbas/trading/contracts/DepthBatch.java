package io.github.arfathabbas.trading.contracts;

import java.util.List;

/**
 * Order books that changed in one engine shard since its previous batch (#40), published to
 * {@link Topics#DEPTH} about every 500 ms. Every so often a shard sends all its books, so a newly
 * started reader has every book, including quiet ones.
 *
 * @param shard     engine shard that sent it (also the Kafka key)
 * @param sequence  batch number within the shard and run
 * @param full      true if the batch holds all of the shard's books, not just changes
 * @param books     at most {@link #MAX_BOOKS}; larger sets are split over several batches
 */
public record DepthBatch(int shard, long sequence, boolean full, List<BookDepth> books) {

    /** Keeps each Kafka message well under Kafka's default 1 MB limit (~0.5 KB per book). */
    public static final int MAX_BOOKS = 500;
}

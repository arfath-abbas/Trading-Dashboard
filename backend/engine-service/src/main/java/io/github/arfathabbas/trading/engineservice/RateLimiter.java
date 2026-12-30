package io.github.arfathabbas.trading.engineservice;

/**
 * Keeps a steady pace: says how many orders may be sent now, given the target rate and how many
 * were sent since the start. Falling behind briefly (e.g. after a pause) is caught up by at most
 * {@link #MAX_BURST_SECONDS} worth of orders, not all at once.
 *
 * <p>A rate of 0 means no limit. One thread only.
 */
final class RateLimiter {

    static final double MAX_BURST_SECONDS = 0.1;

    private final double perSecond;
    private long startNanos = -1;
    private double sent;

    RateLimiter(double perSecond) {
        this.perSecond = perSecond;
    }

    boolean unlimited() {
        return perSecond <= 0;
    }

    /** Orders that may be sent at {@code nowNanos}. Call {@link #recordSent} with what was used. */
    long permitted(long nowNanos) {
        if (unlimited()) {
            return Long.MAX_VALUE;
        }
        if (startNanos < 0) {
            startNanos = nowNanos;
        }
        double allowed = (nowNanos - startNanos) / 1e9 * perSecond;
        double owed = allowed - sent;
        double burst = Math.max(1, perSecond * MAX_BURST_SECONDS);
        if (owed > burst) {
            // Long pause: forget the backlog beyond one burst
            sent = allowed - burst;
            owed = burst;
        }
        return (long) Math.floor(owed);
    }

    void recordSent(long count) {
        sent += count;
    }
}

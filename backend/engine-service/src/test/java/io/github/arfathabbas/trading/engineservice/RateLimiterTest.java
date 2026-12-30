package io.github.arfathabbas.trading.engineservice;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class RateLimiterTest {

    private static final long MS = 1_000_000;

    @Test
    void permitsOrdersInProportionToElapsedTime() {
        RateLimiter limiter = new RateLimiter(1_000);

        assertThat(limiter.permitted(0)).isZero();
        assertThat(limiter.permitted(10 * MS)).isEqualTo(10);

        limiter.recordSent(10);
        assertThat(limiter.permitted(10 * MS)).isZero();
        assertThat(limiter.permitted(25 * MS)).isEqualTo(15);
    }

    @Test
    void afterALongPauseOnlyOneBurstIsCaughtUp() {
        RateLimiter limiter = new RateLimiter(1_000);
        limiter.permitted(0);

        assertThat(limiter.permitted(10_000 * MS)).isEqualTo(100);

        limiter.recordSent(100);
        assertThat(limiter.permitted(10_001 * MS)).isEqualTo(1);
    }

    @Test
    void zeroRateMeansNoLimit() {
        RateLimiter limiter = new RateLimiter(0);

        assertThat(limiter.unlimited()).isTrue();
        assertThat(limiter.permitted(0)).isEqualTo(Long.MAX_VALUE);
    }
}

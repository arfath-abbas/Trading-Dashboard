package io.github.arfathabbas.trading.gateway.security;

import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/**
 * Limits how many guest accounts one IP address can create per hour (#17), so the free server
 * isn't filled with accounts by a script. Kept in memory: it resets when the gateway restarts,
 * which is fine for this purpose.
 */
public class GuestRateLimiter {

    private static final Duration WINDOW = Duration.ofHours(1);
    private static final int CLEANUP_THRESHOLD = 10_000;

    private record Window(Instant start, int count) {
    }

    private final Map<String, Window> windows = new ConcurrentHashMap<>();
    private final int maxPerWindow;
    private final Clock clock;

    public GuestRateLimiter(int maxPerWindow, Clock clock) {
        this.maxPerWindow = maxPerWindow;
        this.clock = clock;
    }

    /** Records an attempt from {@code address}; false if it is over the limit. */
    public boolean tryAcquire(String address) {
        Instant now = clock.instant();
        if (windows.size() > CLEANUP_THRESHOLD) {
            windows.values().removeIf(w -> w.start().plus(WINDOW).isBefore(now));
        }
        Window window = windows.compute(address, (key, current) ->
                current == null || current.start().plus(WINDOW).isBefore(now)
                        ? new Window(now, 1)
                        : new Window(current.start(), current.count() + 1));
        return window.count() <= maxPerWindow;
    }

    /** Attempts from {@code address} in its current window (0 if none). */
    public int attempts(String address) {
        Window window = windows.get(address);
        return window == null || window.start().plus(WINDOW).isBefore(clock.instant()) ? 0 : window.count();
    }
}

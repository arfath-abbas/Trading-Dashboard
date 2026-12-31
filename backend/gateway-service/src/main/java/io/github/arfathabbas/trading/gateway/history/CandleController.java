package io.github.arfathabbas.trading.gateway.history;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import java.sql.Timestamp;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.http.HttpStatus;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/candles")
@Tag(name = "Market data")
@ConditionalOnProperty(name = "gateway.history.enabled", havingValue = "true", matchIfMissing = true)
public class CandleController {

    static final int MAX_MINUTES = 1_440;

    private final JdbcTemplate jdbc;
    private final Clock clock;

    public CandleController(JdbcTemplate jdbc, Clock clock) {
        this.jdbc = jdbc;
        this.clock = clock;
    }

    /**
     * One candle per minute that had trades. Times are the start of the minute in epoch seconds
     * (what the chart library expects).
     */
    public record Candle(long time, long openCents, long highCents, long lowCents, long closeCents, long volume) {
    }

    @GetMapping("/{symbol}")
    @Operation(summary = "One-minute candles for an instrument",
            description = "Oldest first, for the last `minutes` minutes (at most 1440); minutes without trades are left out.")
    List<Candle> candles(@PathVariable String symbol, @RequestParam(defaultValue = "240") int minutes) {
        if (!Instrument.isValidSymbol(symbol)) {
            throw new ResponseStatusException(HttpStatus.BAD_REQUEST, "Invalid symbol");
        }
        int window = Math.clamp(minutes, 1, MAX_MINUTES);
        Instant from = clock.instant().minus(Duration.ofMinutes(window));
        return jdbc.query("""
                SELECT minute, open_cents, high_cents, low_cents, close_cents, volume
                FROM candles_1m WHERE symbol = ? AND minute >= ? ORDER BY minute
                """,
                (rs, n) -> new Candle(rs.getTimestamp("minute").toInstant().getEpochSecond(), rs.getLong("open_cents"),
                        rs.getLong("high_cents"), rs.getLong("low_cents"), rs.getLong("close_cents"), rs.getLong("volume")),
                symbol, Timestamp.from(from));
    }
}

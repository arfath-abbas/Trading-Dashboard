package io.github.arfathabbas.trading.gateway.history;

import io.github.arfathabbas.trading.contracts.TradeEvent;
import java.sql.Array;
import java.sql.Connection;
import java.sql.PreparedStatement;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.List;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Stores trades and keeps the one-minute candles up to date, in one SQL statement per batch.
 *
 * <p>The statement inserts the batch's trades, skipping any already stored (Kafka can deliver a
 * trade twice), and adds only the newly stored ones to their candles. So a redelivered trade
 * neither appears twice nor counts twice in volume. Rows are sent as arrays (one per column) and
 * unpacked with {@code unnest}, so a batch of thousands of trades is a single round trip.
 *
 * <p>A candle's close is the last trade of the batch for that minute. That is correct because each
 * symbol's trades arrive in order (one Kafka partition per symbol).
 */
public class TradeHistoryRepository {

    private static final String SAVE_SQL = """
            WITH input AS (
                SELECT * FROM unnest(?::varchar[], ?::bigint[], ?::bigint[], ?::bigint[], ?::bigint[], ?::bigint[])
                    AS t(symbol, run_id, trade_id, price_cents, quantity, executed_us)
            ),
            inserted AS (
                INSERT INTO trades (symbol, run_id, trade_id, price_cents, quantity, executed_at)
                SELECT symbol, run_id, trade_id, price_cents, quantity,
                       timestamptz 'epoch' + executed_us * interval '1 microsecond'
                FROM input
                ON CONFLICT DO NOTHING
                RETURNING symbol, run_id, trade_id, price_cents, quantity, executed_at
            ),
            minutes AS (
                SELECT symbol,
                       date_trunc('minute', executed_at) AS minute,
                       (array_agg(price_cents ORDER BY executed_at, run_id, trade_id))[1] AS open_cents,
                       max(price_cents) AS high_cents,
                       min(price_cents) AS low_cents,
                       (array_agg(price_cents ORDER BY executed_at DESC, run_id DESC, trade_id DESC))[1] AS close_cents,
                       sum(quantity) AS volume,
                       count(*) AS trade_count
                FROM inserted
                GROUP BY symbol, date_trunc('minute', executed_at)
            )
            INSERT INTO candles_1m AS c (symbol, minute, open_cents, high_cents, low_cents, close_cents, volume, trade_count)
            SELECT symbol, minute, open_cents, high_cents, low_cents, close_cents, volume, trade_count FROM minutes
            ON CONFLICT (symbol, minute) DO UPDATE SET
                high_cents  = GREATEST(c.high_cents, EXCLUDED.high_cents),
                low_cents   = LEAST(c.low_cents, EXCLUDED.low_cents),
                close_cents = EXCLUDED.close_cents,
                volume      = c.volume + EXCLUDED.volume,
                trade_count = c.trade_count + EXCLUDED.trade_count
            """;

    private final JdbcTemplate jdbc;

    public TradeHistoryRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Stores the trades and updates their candles. Returns the number of candles touched. */
    public int save(List<TradeEvent> trades) {
        if (trades.isEmpty()) {
            return 0;
        }
        int n = trades.size();
        String[] symbols = new String[n];
        Long[] runIds = new Long[n];
        Long[] tradeIds = new Long[n];
        Long[] prices = new Long[n];
        Long[] quantities = new Long[n];
        Long[] executedMicros = new Long[n];
        for (int i = 0; i < n; i++) {
            TradeEvent trade = trades.get(i);
            symbols[i] = trade.symbol();
            runIds[i] = trade.runId();
            tradeIds[i] = trade.tradeId();
            prices[i] = trade.priceCents();
            quantities[i] = trade.quantity();
            executedMicros[i] = ChronoUnit.MICROS.between(Instant.EPOCH, trade.executedAt());
        }
        return jdbc.update(connection -> {
            PreparedStatement statement = connection.prepareStatement(SAVE_SQL);
            statement.setArray(1, array(connection, "varchar", symbols));
            statement.setArray(2, array(connection, "bigint", runIds));
            statement.setArray(3, array(connection, "bigint", tradeIds));
            statement.setArray(4, array(connection, "bigint", prices));
            statement.setArray(5, array(connection, "bigint", quantities));
            statement.setArray(6, array(connection, "bigint", executedMicros));
            return statement;
        });
    }

    /** Deletes trades and candles older than the given times. Returns {trades, candles} deleted. */
    public int[] deleteOlderThan(Instant tradesBefore, Instant candlesBefore) {
        int trades = jdbc.update("DELETE FROM trades WHERE executed_at < ?", Timestamp.from(tradesBefore));
        int candles = jdbc.update("DELETE FROM candles_1m WHERE minute < ?", Timestamp.from(candlesBefore));
        return new int[] {trades, candles};
    }

    private static Array array(Connection connection, String type, Object[] values) throws SQLException {
        return connection.createArrayOf(type, values);
    }
}

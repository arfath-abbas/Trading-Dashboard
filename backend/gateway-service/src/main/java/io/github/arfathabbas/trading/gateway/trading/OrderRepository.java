package io.github.arfathabbas.trading.gateway.trading;

import io.github.arfathabbas.trading.contracts.OrderSide;
import io.github.arfathabbas.trading.contracts.OrderType;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowMapper;

/** Users' orders and their fills. */
class OrderRepository {

    private static final RowMapper<OrderRow> ROW = OrderRepository::map;

    private final JdbcTemplate jdbc;

    OrderRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    /** Stores a new PENDING order; false if an order with this ref already exists. */
    boolean insertPending(OrderRow order) {
        return jdbc.update("""
                INSERT INTO orders (ref, account_id, symbol, side, type, price_cents, quantity, reserved_cash_cents,
                                    status, created_at, updated_at)
                VALUES (?, ?, ?, ?, ?, ?, ?, ?, 'PENDING', ?, ?)
                ON CONFLICT (ref) DO NOTHING
                """, order.ref(), order.accountId(), order.symbol(), order.side().name(), order.type().name(),
                order.priceCents(), order.quantity(), order.reservedCashCents(),
                Timestamp.from(order.createdAt()), Timestamp.from(order.updatedAt())) == 1;
    }

    Optional<OrderRow> find(UUID ref) {
        return jdbc.query("SELECT * FROM orders WHERE ref = ?", ROW, ref).stream().findFirst();
    }

    /** Reads the order and locks its row until the transaction ends, so events for it apply one at a time. */
    Optional<OrderRow> lock(UUID ref) {
        return jdbc.query("SELECT * FROM orders WHERE ref = ? FOR UPDATE", ROW, ref).stream().findFirst();
    }

    void delete(UUID ref) {
        jdbc.update("DELETE FROM orders WHERE ref = ?", ref);
    }

    void markOpen(UUID ref, long runId, Instant now) {
        jdbc.update("UPDATE orders SET status = 'OPEN', run_id = ?, updated_at = ? WHERE ref = ? AND status = 'PENDING'",
                runId, Timestamp.from(now), ref);
    }

    /** Records a fill once; false if this fill was already recorded (delivered twice). */
    boolean recordFill(UUID ref, long runId, long tradeId, long priceCents, long quantity, Instant at) {
        return jdbc.update("""
                INSERT INTO fills (order_ref, run_id, trade_id, price_cents, quantity, filled_at)
                VALUES (?, ?, ?, ?, ?, ?)
                ON CONFLICT DO NOTHING
                """, ref, runId, tradeId, priceCents, quantity, Timestamp.from(at)) == 1;
    }

    void addFill(UUID ref, long quantity, long costCents, long releasedCents, Long runId, Instant now) {
        jdbc.update("""
                UPDATE orders SET
                    filled_quantity = filled_quantity + ?,
                    filled_cost_cents = filled_cost_cents + ?,
                    reserved_cash_cents = reserved_cash_cents - ?,
                    status = CASE WHEN filled_quantity + ? >= quantity THEN 'FILLED' ELSE 'OPEN' END,
                    run_id = COALESCE(run_id, ?),
                    updated_at = ?
                WHERE ref = ?
                """, quantity, costCents, releasedCents, quantity, runId, Timestamp.from(now), ref);
    }

    void close(UUID ref, String status, String reason, Instant now) {
        jdbc.update("""
                UPDATE orders SET status = ?, reason = ?, reserved_cash_cents = 0, updated_at = ?
                WHERE ref = ? AND status IN ('PENDING', 'OPEN')
                """, status, reason, Timestamp.from(now), ref);
    }

    /** Open orders that a previous engine run accepted; that run's books are gone (#19). */
    List<OrderRow> openFromOtherRuns(long runId) {
        return jdbc.query("SELECT * FROM orders WHERE status = 'OPEN' AND run_id IS NOT NULL AND run_id <> ?", ROW, runId);
    }

    List<OrderRow> recent(UUID account, int limit) {
        return jdbc.query("SELECT * FROM orders WHERE account_id = ? ORDER BY created_at DESC LIMIT ?", ROW, account, limit);
    }

    private static OrderRow map(ResultSet rs, int n) throws SQLException {
        return new OrderRow(
                rs.getObject("ref", UUID.class),
                rs.getObject("account_id", UUID.class),
                rs.getString("symbol"),
                OrderSide.valueOf(rs.getString("side")),
                OrderType.valueOf(rs.getString("type")),
                rs.getLong("price_cents"),
                rs.getLong("quantity"),
                rs.getLong("filled_quantity"),
                rs.getLong("filled_cost_cents"),
                rs.getLong("reserved_cash_cents"),
                rs.getString("status"),
                rs.getString("reason"),
                rs.getObject("run_id", Long.class),
                rs.getTimestamp("created_at").toInstant(),
                rs.getTimestamp("updated_at").toInstant());
    }
}

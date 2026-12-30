package io.github.arfathabbas.trading.gateway.trading;

import io.github.arfathabbas.trading.gateway.trading.TradingViews.AccountView;
import io.github.arfathabbas.trading.gateway.trading.TradingViews.PositionView;
import java.sql.Timestamp;
import java.time.Instant;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * Guests' cash and shares (#18). Every reservation is a single conditional UPDATE ("set aside X if
 * at least X is free"), so two orders placed at the same moment can never both use the same money
 * or shares, without any locking in Java.
 */
class AccountRepository {

    private final JdbcTemplate jdbc;

    AccountRepository(JdbcTemplate jdbc) {
        this.jdbc = jdbc;
    }

    void create(UUID id, Instant createdAt, Instant expiresAt, long cashCents) {
        jdbc.update("INSERT INTO accounts (id, created_at, expires_at, cash_cents) VALUES (?, ?, ?, ?)",
                id, Timestamp.from(createdAt), Timestamp.from(expiresAt), cashCents);
    }

    void addShares(UUID account, String symbol, long quantity, long costCents) {
        jdbc.update("""
                INSERT INTO positions (account_id, symbol, quantity, cost_cents) VALUES (?, ?, ?, ?)
                ON CONFLICT (account_id, symbol) DO UPDATE SET
                    quantity = positions.quantity + EXCLUDED.quantity,
                    cost_cents = positions.cost_cents + EXCLUDED.cost_cents
                """, account, symbol, quantity, costCents);
    }

    /** Sets aside cash for a buy order; false if not enough is free. */
    boolean reserveCash(UUID account, long cents) {
        return jdbc.update("""
                UPDATE accounts SET reserved_cash_cents = reserved_cash_cents + ?
                WHERE id = ? AND cash_cents - reserved_cash_cents >= ?
                """, cents, account, cents) == 1;
    }

    void releaseCash(UUID account, long cents) {
        jdbc.update("UPDATE accounts SET reserved_cash_cents = reserved_cash_cents - ? WHERE id = ?", cents, account);
    }

    /** Sets aside shares for a sell order; false if not enough are free. */
    boolean reserveShares(UUID account, String symbol, long quantity) {
        return jdbc.update("""
                UPDATE positions SET reserved_quantity = reserved_quantity + ?
                WHERE account_id = ? AND symbol = ? AND quantity - reserved_quantity >= ?
                """, quantity, account, symbol, quantity) == 1;
    }

    void releaseShares(UUID account, String symbol, long quantity) {
        jdbc.update("UPDATE positions SET reserved_quantity = reserved_quantity - ? WHERE account_id = ? AND symbol = ?",
                quantity, account, symbol);
    }

    /** A buy filled: pay {@code costCents} and free the cash that was set aside for those shares. */
    void payForBuy(UUID account, long costCents, long releasedCents) {
        jdbc.update("""
                UPDATE accounts SET cash_cents = cash_cents - ?, reserved_cash_cents = reserved_cash_cents - ?
                WHERE id = ?
                """, costCents, releasedCents, account);
    }

    /**
     * A sell filled: hand over the shares (they were set aside), take their share of the cost
     * basis off (average cost), and receive the money.
     */
    void settleSell(UUID account, String symbol, long quantity, long proceedsCents) {
        jdbc.update("""
                UPDATE positions SET
                    cost_cents = cost_cents - (cost_cents * ? / NULLIF(quantity, 0)),
                    quantity = quantity - ?,
                    reserved_quantity = reserved_quantity - ?
                WHERE account_id = ? AND symbol = ?
                """, quantity, quantity, quantity, account, symbol);
        jdbc.update("DELETE FROM positions WHERE account_id = ? AND symbol = ? AND quantity = 0", account, symbol);
        jdbc.update("UPDATE accounts SET cash_cents = cash_cents + ? WHERE id = ?", proceedsCents, account);
    }

    boolean exists(UUID account) {
        Integer count = jdbc.queryForObject("SELECT count(*) FROM accounts WHERE id = ?", Integer.class, account);
        return count != null && count > 0;
    }

    Optional<AccountView> view(UUID account) {
        List<AccountView> accounts = jdbc.query(
                "SELECT id, expires_at, cash_cents, reserved_cash_cents FROM accounts WHERE id = ?",
                (rs, n) -> new AccountView(rs.getString("id"), rs.getTimestamp("expires_at").toInstant(),
                        rs.getLong("cash_cents"), rs.getLong("reserved_cash_cents"), List.of()),
                account);
        if (accounts.isEmpty()) {
            return Optional.empty();
        }
        List<PositionView> positions = jdbc.query(
                "SELECT symbol, quantity, reserved_quantity, cost_cents FROM positions WHERE account_id = ? ORDER BY symbol",
                (rs, n) -> new PositionView(rs.getString("symbol"), rs.getLong("quantity"),
                        rs.getLong("reserved_quantity"), rs.getLong("cost_cents")),
                account);
        AccountView base = accounts.getFirst();
        return Optional.of(new AccountView(base.accountId(), base.expiresAt(), base.cashCents(),
                base.reservedCashCents(), positions));
    }

    int deleteExpired(Instant now) {
        return jdbc.update("DELETE FROM accounts WHERE expires_at < ?", Timestamp.from(now));
    }
}

package io.github.arfathabbas.trading.gateway.trading;

import io.github.arfathabbas.trading.gateway.stream.PriceStreamHandler;
import java.util.UUID;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * Pushes a user's latest balances and orders to their open browser tabs over the WebSocket, after
 * anything about their account changes. Sends nothing (and reads nothing) if they have no tab open.
 */
public class UserUpdates {

    private static final Logger log = LoggerFactory.getLogger(UserUpdates.class);

    private final TradingService trading;
    private final PriceStreamHandler stream;

    public UserUpdates(TradingService trading, PriceStreamHandler stream) {
        this.trading = trading;
        this.stream = stream;
    }

    public void accountChanged(UUID account) {
        if (!stream.hasAccount(account)) {
            return;
        }
        try {
            stream.sendToAccount(account, new AccountMessage("account", trading.account(account), trading.recentOrders(account)));
        } catch (TradingException e) {
            log.debug("Account {} is gone: {}", account, e.getMessage());
        }
    }

    /** Server to browser: the user's balances, holdings and recent orders. */
    public record AccountMessage(String type, TradingViews.AccountView account, java.util.List<TradingViews.OrderView> orders) {
    }
}

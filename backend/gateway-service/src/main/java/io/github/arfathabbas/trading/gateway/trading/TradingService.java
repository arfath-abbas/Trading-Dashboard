package io.github.arfathabbas.trading.gateway.trading;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import io.github.arfathabbas.trading.contracts.Instruments;
import io.github.arfathabbas.trading.contracts.OrderCommand;
import io.github.arfathabbas.trading.contracts.OrderEvent;
import io.github.arfathabbas.trading.contracts.OrderSide;
import io.github.arfathabbas.trading.contracts.OrderType;
import io.github.arfathabbas.trading.contracts.Topics;
import io.github.arfathabbas.trading.gateway.GatewayProperties;
import io.github.arfathabbas.trading.gateway.prices.PriceBoard;
import io.github.arfathabbas.trading.gateway.trading.TradingViews.AccountView;
import io.github.arfathabbas.trading.gateway.trading.TradingViews.OrderView;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.http.HttpStatus;
import org.springframework.kafka.core.KafkaTemplate;
import org.springframework.transaction.support.TransactionTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Guest accounts, placing and cancelling orders with the pre-trade risk check (#18, #38), and
 * applying what the engine reports back (#37).
 *
 * <p>Placing an order, in one database transaction: store it as PENDING (a repeated order ref
 * returns the existing order, so a double-submit creates one order), set aside the cash or shares
 * it needs (refused if not enough is free), and send it to Kafka. If Kafka can't be reached the
 * transaction rolls back, so nothing is left set aside.
 *
 * <p>Applying engine events, also one transaction each, with the order row locked: fills pay and
 * deliver shares and free what was set aside; cancels and rejections free whatever is still set
 * aside. A fill delivered twice is applied once.
 */
public class TradingService {

    /** Most money a single order can involve, $10 million; keeps sums far from overflowing. */
    static final long MAX_ORDER_VALUE_CENTS = 1_000_000_000L;
    static final int RECENT_ORDERS = 100;
    private static final long SEND_TIMEOUT_SECONDS = 5;

    private final AccountRepository accounts;
    private final OrderRepository orders;
    private final TransactionTemplate transaction;
    private final KafkaTemplate<String, String> kafka;
    private final JsonMapper json;
    private final PriceBoard prices;
    private final Clock clock;
    private final GatewayProperties.Guests guests;
    private final Map<String, Instrument> instruments =
            Instruments.all().stream().collect(Collectors.toMap(Instrument::symbol, Function.identity()));

    public TradingService(AccountRepository accounts, OrderRepository orders, TransactionTemplate transaction,
            KafkaTemplate<String, String> kafka, JsonMapper json, PriceBoard prices, Clock clock,
            GatewayProperties.Guests guests) {
        this.accounts = accounts;
        this.orders = orders;
        this.transaction = transaction;
        this.kafka = kafka;
        this.json = json;
        this.prices = prices;
        this.clock = clock;
        this.guests = guests;
    }

    /** A new guest with starting cash and a few holdings (#18). Returns the account id and expiry. */
    public AccountView createGuest() {
        UUID id = UUID.randomUUID();
        Instant now = clock.instant();
        Instant expires = now.plus(guests.lifetime());
        transaction.executeWithoutResult(status -> {
            accounts.create(id, now, expires, guests.startingCashCents());
            for (Instrument instrument : startingHoldings(id)) {
                long price = currentPrice(instrument.symbol(), instrument.startPriceCents());
                accounts.addShares(id, instrument.symbol(), guests.startingShares(), price * guests.startingShares());
            }
        });
        return account(id);
    }

    public AccountView account(UUID account) {
        return accounts.view(account).orElseThrow(() ->
                new TradingException(HttpStatus.UNAUTHORIZED, "Session expired", "Start a new demo session."));
    }

    public List<OrderView> recentOrders(UUID account) {
        return orders.recent(account, RECENT_ORDERS).stream().map(OrderRow::toView).toList();
    }

    /** Checks, sets aside and sends a new order. Returns it as PENDING (or as it is, if already placed). */
    public OrderView place(UUID account, UUID ref, String symbol, OrderSide side, OrderType type, Long limitPrice,
            long quantity) {
        Instrument instrument = instruments.get(symbol);
        if (instrument == null) {
            throw new TradingException(HttpStatus.BAD_REQUEST, "Unknown instrument", "No instrument " + symbol + ".");
        }
        long price = type == OrderType.LIMIT ? requireLimit(limitPrice) : protectionPrice(symbol, side);
        if (Math.multiplyHigh(price, quantity) != 0 || price * quantity > MAX_ORDER_VALUE_CENTS) {
            throw new TradingException(HttpStatus.BAD_REQUEST, "Order too large", "An order can be worth at most $10,000,000.");
        }

        Instant now = clock.instant();
        OrderRow order = new OrderRow(ref, account, symbol, side, type, price, quantity, 0, 0,
                side == OrderSide.BUY ? price * quantity : 0, OrderRow.PENDING, null, null, now, now);
        OrderRow existing = transaction.execute(status -> reserve(order));
        if (existing != null) {
            return existing.toView(); // the same order sent twice
        }
        // Sent only after the order is committed: the engine answers within milliseconds, and its
        // events must find the order, or they would be skipped and the order would stay PENDING
        try {
            send(OrderCommand.place(ref.toString(), account.toString(), symbol, side, type, price, quantity, now));
        } catch (TradingException e) {
            undo(ref);
            throw e;
        }
        return order.toView();
    }

    /** Stores the order and sets aside its cash or shares. Returns the stored order if this ref was already used. */
    private OrderRow reserve(OrderRow order) {
        if (!orders.insertPending(order)) {
            OrderRow existing = orders.find(order.ref()).orElseThrow();
            if (!existing.accountId().equals(order.accountId())) {
                throw TradingException.refTaken();
            }
            return existing;
        }
        UUID account = order.accountId();
        if (order.side() == OrderSide.BUY && !accounts.reserveCash(account, order.reservedCashCents())) {
            AccountView view = account(account);
            throw TradingException.notEnoughCash(order.reservedCashCents(), view.cashCents() - view.reservedCashCents());
        }
        if (order.side() == OrderSide.SELL && !accounts.reserveShares(account, order.symbol(), order.quantity())) {
            long free = account(account).positions().stream().filter(p -> p.symbol().equals(order.symbol()))
                    .mapToLong(p -> p.quantity() - p.reservedQuantity()).sum();
            throw TradingException.notEnoughShares(order.symbol(), order.quantity(), free);
        }
        return null;
    }

    /** The order could not be sent: free what it set aside and forget it, so a retry with the same ref places it. */
    private void undo(UUID ref) {
        transaction.executeWithoutResult(status -> orders.lock(ref)
                .filter(o -> OrderRow.PENDING.equals(o.status()))
                .ifPresent(o -> {
                    release(o);
                    orders.delete(ref);
                }));
    }

    /** Asks the engine to cancel an open order; the CANCELLED event then frees what was set aside. */
    public OrderView cancel(UUID account, UUID ref) {
        OrderRow order = orders.find(ref).filter(o -> o.accountId().equals(account))
                .orElseThrow(TradingException::notFound);
        if (order.isFinal()) {
            throw TradingException.notOpen(order.status());
        }
        send(OrderCommand.cancel(ref.toString(), account.toString(), order.symbol(), clock.instant()));
        return order.toView();
    }

    /**
     * Applies one engine event. Returns the accounts whose orders or balances changed (to notify
     * them); events for orders this gateway doesn't know (e.g. expired guests) are ignored.
     */
    public Set<UUID> apply(OrderEvent event) {
        Set<UUID> changed = new LinkedHashSet<>();
        transaction.executeWithoutResult(status -> {
            if (event.kind() == OrderEvent.Kind.ENGINE_STARTED) {
                for (OrderRow order : orders.openFromOtherRuns(event.runId())) {
                    orders.lock(order.ref()).filter(o -> !o.isFinal()).ifPresent(o -> {
                        release(o);
                        orders.close(o.ref(), OrderRow.CANCELLED, "The exchange restarted", clock.instant());
                        changed.add(o.accountId());
                    });
                }
                return;
            }
            UUID ref = parse(event.orderRef());
            OrderRow order = ref == null ? null : orders.lock(ref).orElse(null);
            if (order == null) {
                return;
            }
            Instant now = clock.instant();
            switch (event.kind()) {
                case ACCEPTED -> orders.markOpen(ref, event.runId(), now);
                case FILL -> applyFill(order, event, now);
                case CANCELLED, REJECTED -> {
                    if (!order.isFinal()) {
                        release(order);
                        String closed = event.kind() == OrderEvent.Kind.REJECTED && OrderRow.PENDING.equals(order.status())
                                ? OrderRow.REJECTED : OrderRow.CANCELLED;
                        orders.close(ref, closed, event.reason(), now);
                    }
                }
                default -> { }
            }
            changed.add(order.accountId());
        });
        return changed;
    }


    public int deleteExpiredGuests() {
        return accounts.deleteExpired(clock.instant());
    }

    private void applyFill(OrderRow order, OrderEvent fill, Instant now) {
        if (!orders.recordFill(order.ref(), fill.runId(), fill.tradeId(), fill.priceCents(), fill.quantity(), fill.at())) {
            return; // already applied
        }
        long quantity = Math.min(fill.quantity(), order.unfilledQuantity());
        long value = fill.priceCents() * quantity;
        long released = 0;
        if (order.side() == OrderSide.BUY) {
            // Cash was set aside at the order's price; the fill can only be at that price or better
            released = Math.min(order.reservedCashCents(), order.priceCents() * quantity);
            accounts.payForBuy(order.accountId(), value, released);
            accounts.addShares(order.accountId(), order.symbol(), quantity, value);
        } else {
            accounts.settleSell(order.accountId(), order.symbol(), quantity, value);
        }
        orders.addFill(order.ref(), quantity, value, released, fill.runId(), now);
    }

    /** Frees whatever the order still has set aside. */
    private void release(OrderRow order) {
        if (order.side() == OrderSide.BUY) {
            accounts.releaseCash(order.accountId(), order.reservedCashCents());
        } else {
            accounts.releaseShares(order.accountId(), order.symbol(), order.unfilledQuantity());
        }
    }

    private void send(OrderCommand command) {
        try {
            kafka.send(Topics.ORDERS, command.symbol(), json.writeValueAsString(command))
                    .get(SEND_TIMEOUT_SECONDS, TimeUnit.SECONDS);
        } catch (InterruptedException e) {
            Thread.currentThread().interrupt();
            throw unavailable();
        } catch (ExecutionException | TimeoutException e) {
            throw unavailable();
        }
    }

    private static TradingException unavailable() {
        return new TradingException(HttpStatus.SERVICE_UNAVAILABLE, "Exchange unavailable",
                "The order could not be sent. Nothing was placed; please try again.");
    }

    private static long requireLimit(Long limitPrice) {
        if (limitPrice == null || limitPrice <= 0) {
            throw new TradingException(HttpStatus.BAD_REQUEST, "Limit price needed", "A limit order needs a price.");
        }
        return limitPrice;
    }

    /**
     * The worst price a market order may trade at: the best offer (or last price) plus or minus
     * {@code gateway.guests.market-protection}. The engine cancels whatever can't fill within it.
     */
    private long protectionPrice(String symbol, OrderSide side) {
        InstrumentPrice price = prices.get(symbol);
        if (price == null) {
            throw TradingException.noPrice(symbol);
        }
        double protection = guests.marketProtection();
        if (side == OrderSide.BUY) {
            long reference = price.bestAskCents() > 0 ? price.bestAskCents() : price.lastPriceCents();
            return Math.max(1, (long) Math.ceil(reference * (1 + protection)));
        }
        long reference = price.bestBidCents() > 0 ? price.bestBidCents() : price.lastPriceCents();
        return Math.max(1, (long) Math.floor(reference * (1 - protection)));
    }

    private long currentPrice(String symbol, long fallback) {
        InstrumentPrice price = prices.get(symbol);
        return price != null && price.lastPriceCents() > 0 ? price.lastPriceCents() : fallback;
    }

    /** A few different instruments per guest, picked from the account id so guests differ. */
    private List<Instrument> startingHoldings(UUID id) {
        List<Instrument> all = Instruments.all();
        Set<Instrument> picked = new LinkedHashSet<>();
        long seed = id.getMostSignificantBits() ^ id.getLeastSignificantBits();
        for (int k = 0; picked.size() < Math.min(guests.startingHoldings(), all.size()); k++) {
            picked.add(all.get((int) Math.floorMod(seed + 7_919L * k, (long) all.size())));
        }
        return List.copyOf(picked);
    }

    private static UUID parse(String ref) {
        try {
            return ref == null ? null : UUID.fromString(ref);
        } catch (IllegalArgumentException e) {
            return null;
        }
    }
}

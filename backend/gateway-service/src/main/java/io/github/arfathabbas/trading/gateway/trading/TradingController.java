package io.github.arfathabbas.trading.gateway.trading;

import io.github.arfathabbas.trading.contracts.OrderSide;
import io.github.arfathabbas.trading.contracts.OrderType;
import io.github.arfathabbas.trading.gateway.security.GuestRateLimiter;
import io.github.arfathabbas.trading.gateway.security.GuestTokens;
import io.github.arfathabbas.trading.gateway.trading.TradingViews.AccountView;
import io.github.arfathabbas.trading.gateway.trading.TradingViews.OrderView;
import io.github.arfathabbas.trading.gateway.trading.TradingViews.SessionView;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.security.SecurityRequirement;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import jakarta.validation.constraints.NotNull;
import jakarta.validation.constraints.Pattern;
import java.time.Instant;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.security.core.annotation.AuthenticationPrincipal;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api")
@Tag(name = "Trading", description = "Guest sessions, orders and balances")
class TradingController {

    private final TradingService trading;
    private final GuestTokens tokens;
    private final GuestRateLimiter guestLimiter;
    private final UserUpdates updates;

    TradingController(TradingService trading, GuestTokens tokens, GuestRateLimiter guestLimiter, UserUpdates updates) {
        this.trading = trading;
        this.tokens = tokens;
        this.guestLimiter = guestLimiter;
        this.updates = updates;
    }

    @PostMapping("/session")
    @Operation(summary = "Start a demo session",
            description = "Creates a temporary guest trader with starting cash and shares, and returns its token. "
                    + "Limited per IP address.")
    ResponseEntity<SessionView> startSession(HttpServletRequest request) {
        if (!guestLimiter.tryAcquire(request.getRemoteAddr())) {
            throw new TradingException(HttpStatus.TOO_MANY_REQUESTS, "Too many demo sessions",
                    "Too many demo sessions from this address. Please try again later.");
        }
        AccountView account = trading.createGuest();
        UUID id = UUID.fromString(account.accountId());
        String token = tokens.issue(id, Instant.now(), account.expiresAt());
        return ResponseEntity.status(HttpStatus.CREATED).body(new SessionView(token, account.accountId(), account.expiresAt()));
    }

    @GetMapping("/account")
    @Operation(summary = "Your cash and shares", security = @SecurityRequirement(name = "guest"))
    AccountView account(@AuthenticationPrincipal Jwt jwt) {
        return trading.account(accountOf(jwt));
    }

    @GetMapping("/orders")
    @Operation(summary = "Your 100 most recent orders, newest first", security = @SecurityRequirement(name = "guest"))
    List<OrderView> orders(@AuthenticationPrincipal Jwt jwt) {
        return trading.recentOrders(accountOf(jwt));
    }

    @PostMapping("/orders")
    @Operation(summary = "Place an order",
            description = "Checks you can afford it, sets the cash or shares aside, and sends it to the exchange. "
                    + "Returns the order as PENDING; fills arrive over the WebSocket. Sending the same orderRef "
                    + "again returns the existing order instead of placing a second one.",
            security = @SecurityRequirement(name = "guest"))
    ResponseEntity<OrderView> place(@AuthenticationPrincipal Jwt jwt, @Valid @RequestBody PlaceOrderRequest request) {
        UUID account = accountOf(jwt);
        OrderView order = trading.place(account, request.orderRef(), request.symbol(), request.side(), request.type(),
                request.priceCents(), request.quantity());
        updates.accountChanged(account);
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(order);
    }

    @DeleteMapping("/orders/{orderRef}")
    @Operation(summary = "Cancel an open order", description = "The cancel is confirmed over the WebSocket.",
            security = @SecurityRequirement(name = "guest"))
    ResponseEntity<OrderView> cancel(@AuthenticationPrincipal Jwt jwt, @PathVariable UUID orderRef) {
        return ResponseEntity.status(HttpStatus.ACCEPTED).body(trading.cancel(accountOf(jwt), orderRef));
    }

    private static UUID accountOf(Jwt jwt) {
        return UUID.fromString(jwt.getSubject());
    }

    /**
     * @param orderRef    a new UUID chosen by the browser; repeating it never places a second order
     * @param priceCents  limit price in cents; required for LIMIT, ignored for MARKET
     */
    record PlaceOrderRequest(
            @NotNull UUID orderRef,
            @NotNull @Pattern(regexp = "[A-Z0-9]{1,8}") String symbol,
            @NotNull OrderSide side,
            @NotNull OrderType type,
            @Min(1) @Max(100_000_000) Long priceCents,
            @Min(1) @Max(1_000_000) long quantity) {
    }
}

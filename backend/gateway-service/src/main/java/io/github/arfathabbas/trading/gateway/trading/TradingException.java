package io.github.arfathabbas.trading.gateway.trading;

import org.springframework.http.HttpStatus;

/** A request the trading API refuses, with the HTTP status and a message the user can read. */
public class TradingException extends RuntimeException {

    private final HttpStatus status;
    private final String title;

    public TradingException(HttpStatus status, String title, String detail) {
        super(detail);
        this.status = status;
        this.title = title;
    }

    public HttpStatus status() {
        return status;
    }

    public String title() {
        return title;
    }

    static TradingException notEnoughCash(long neededCents, long freeCents) {
        return new TradingException(HttpStatus.UNPROCESSABLE_CONTENT, "Not enough cash",
                "This order needs $%s but only $%s is available.".formatted(dollars(neededCents), dollars(freeCents)));
    }

    static TradingException notEnoughShares(String symbol, long needed, long free) {
        return new TradingException(HttpStatus.UNPROCESSABLE_CONTENT, "Not enough shares",
                "You want to sell %d %s but only have %d available.".formatted(needed, symbol, free));
    }

    static TradingException noPrice(String symbol) {
        return new TradingException(HttpStatus.UNPROCESSABLE_CONTENT, "No price yet",
                "There is no current price for %s, so a market order can't be protected. Use a limit order.".formatted(symbol));
    }

    static TradingException notFound() {
        return new TradingException(HttpStatus.NOT_FOUND, "Order not found", "No such order on this account.");
    }

    static TradingException notOpen(String status) {
        return new TradingException(HttpStatus.CONFLICT, "Order is not open",
                "The order is %s, so it can't be cancelled.".formatted(status.toLowerCase()));
    }

    static TradingException refTaken() {
        return new TradingException(HttpStatus.CONFLICT, "Order reference already used",
                "Choose a new order reference.");
    }

    private static String dollars(long cents) {
        return "%,.2f".formatted(cents / 100.0);
    }
}

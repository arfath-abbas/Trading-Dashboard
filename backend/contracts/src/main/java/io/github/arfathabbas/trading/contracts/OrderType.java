package io.github.arfathabbas.trading.contracts;

/** LIMIT waits in the book for its price or better; MARKET trades now and never waits. */
public enum OrderType {
    LIMIT,
    MARKET
}

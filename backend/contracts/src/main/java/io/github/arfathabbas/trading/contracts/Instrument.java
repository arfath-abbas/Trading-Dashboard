package io.github.arfathabbas.trading.contracts;

import java.util.Objects;
import java.util.regex.Pattern;

/**
 * Something that can be traded: one made-up company's shares.
 *
 * @param symbol           short code shown in the table, 1 to 8 capital letters or digits
 * @param name             company name
 * @param sector           sector used for filtering and grouping, e.g. "Technology"
 * @param startPriceCents  price the bots start trading around
 */
public record Instrument(String symbol, String name, String sector, long startPriceCents) {

    private static final Pattern SYMBOL = Pattern.compile("[A-Z0-9]{1,8}");

    public Instrument {
        Objects.requireNonNull(name, "name");
        Objects.requireNonNull(sector, "sector");
        if (!isValidSymbol(symbol)) {
            throw new IllegalArgumentException("invalid symbol: " + symbol);
        }
        if (startPriceCents <= 0) {
            throw new IllegalArgumentException("startPriceCents must be positive: " + startPriceCents);
        }
    }

    /** Whether the text has the shape of a symbol. Use it to validate input from clients. */
    public static boolean isValidSymbol(String symbol) {
        return symbol != null && SYMBOL.matcher(symbol).matches();
    }
}

package io.github.arfathabbas.trading.contracts;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Random;
import java.util.Set;

/**
 * Makes up instruments (companies) from a seed: the same seed always gives the same list.
 *
 * <p>Each company gets an invented name built from syllables plus a sector word and a suffix
 * ("Corvex Robotics plc"), a ticker symbol taken from that name ("CORV"), a sector, and a start
 * price between $1 and $500 spread evenly on a log scale (as many cheap shares as expensive ones).
 * The list is sorted by symbol.
 */
final class InstrumentGenerator {

    private static final String[] SYLLABLES = {
        "ar", "bel", "cor", "dex", "el", "fin", "gal", "hal", "ion", "jor", "kel", "lum", "mor",
        "nex", "or", "pra", "quin", "ros", "sol", "tal", "ul", "ver", "wex", "xan", "yor", "zen",
        "ba", "ca", "da", "fa", "ka", "la", "ma", "na", "ra", "sa", "ta", "va", "vo", "tri",
    };

    private record Sector(String name, String[] words) {
    }

    private static final Sector[] SECTORS = {
        new Sector("Technology", new String[] {"Robotics", "Systems", "Software", "Semiconductors", "Networks"}),
        new Sector("Energy", new String[] {"Energy", "Power", "Oil & Gas", "Solar", "Renewables"}),
        new Sector("Financials", new String[] {"Capital", "Bank", "Insurance", "Securities", "Payments"}),
        new Sector("Healthcare", new String[] {"Pharma", "Biotech", "Health", "Medical", "Diagnostics"}),
        new Sector("Consumer", new String[] {"Foods", "Retail", "Brands", "Beverages", "Apparel"}),
        new Sector("Industrials", new String[] {"Engineering", "Aerospace", "Logistics", "Machinery", "Rail"}),
        new Sector("Materials", new String[] {"Mining", "Chemicals", "Steel", "Metals", "Paper"}),
        new Sector("Utilities", new String[] {"Water", "Utilities", "Grid", "Gas"}),
        new Sector("Telecom", new String[] {"Telecom", "Mobile", "Broadband", "Media"}),
        new Sector("Real Estate", new String[] {"Properties", "Estates", "Realty", "Land"}),
    };

    private static final String[] SUFFIXES = {"plc", "Group", "Holdings", "Ltd", "Inc"};
    private static final double MIN_PRICE_CENTS = 100;
    private static final double MAX_PRICE_CENTS = 50_000;

    private InstrumentGenerator() {
    }

    static List<Instrument> generate(int count, long seed) {
        Random random = new Random(seed);
        Set<String> symbols = new HashSet<>();
        List<Instrument> instruments = new ArrayList<>(count);

        for (int i = 0; i < count; i++) {
            String word = inventWord(random);
            Sector sector = SECTORS[random.nextInt(SECTORS.length)];
            String name = word + " " + sector.words()[random.nextInt(sector.words().length)]
                    + " " + SUFFIXES[random.nextInt(SUFFIXES.length)];
            String symbol = uniqueSymbol(word, random, symbols);
            long price = Math.round(Math.exp(
                    Math.log(MIN_PRICE_CENTS) + random.nextDouble() * Math.log(MAX_PRICE_CENTS / MIN_PRICE_CENTS)));
            instruments.add(new Instrument(symbol, name, sector.name(), price));
        }

        instruments.sort(Comparator.comparing(Instrument::symbol));
        return List.copyOf(instruments);
    }

    private static String inventWord(Random random) {
        int parts = 2 + random.nextInt(2);
        StringBuilder word = new StringBuilder();
        for (int p = 0; p < parts; p++) {
            word.append(SYLLABLES[random.nextInt(SYLLABLES.length)]);
        }
        word.setCharAt(0, Character.toUpperCase(word.charAt(0)));
        return word.toString();
    }

    /** Ticker from the start of the word (4 letters, then 3 or 5); random letters if all are taken. */
    private static String uniqueSymbol(String word, Random random, Set<String> taken) {
        String letters = word.toUpperCase(Locale.ROOT);
        for (int length : new int[] {4, 3, 5}) {
            if (letters.length() >= length && taken.add(letters.substring(0, length))) {
                return letters.substring(0, length);
            }
        }
        while (true) {
            StringBuilder symbol = new StringBuilder(letters.substring(0, Math.min(2, letters.length())));
            while (symbol.length() < 4) {
                symbol.append((char) ('A' + random.nextInt(26)));
            }
            if (taken.add(symbol.toString())) {
                return symbol.toString();
            }
        }
    }
}

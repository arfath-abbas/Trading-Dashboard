package io.github.arfathabbas.trading.contracts;

import java.util.List;

/**
 * The list of tradable instruments: 10,000 made-up companies generated from a fixed seed (#14).
 * Engine, gateway and tests all read it from here, so they always agree.
 */
public final class Instruments {

    public static final int COUNT = 10_000;
    public static final long SEED = 2026;

    private static final List<Instrument> ALL = InstrumentGenerator.generate(COUNT, SEED);

    private Instruments() {
    }

    /** All instruments, sorted by symbol. */
    public static List<Instrument> all() {
        return ALL;
    }

    /** A different made-up list, e.g. a small one for tests. Same count and seed give the same list. */
    public static List<Instrument> generate(int count, long seed) {
        return InstrumentGenerator.generate(count, seed);
    }
}

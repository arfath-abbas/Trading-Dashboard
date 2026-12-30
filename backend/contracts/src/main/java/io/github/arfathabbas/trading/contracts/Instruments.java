package io.github.arfathabbas.trading.contracts;

import java.util.List;

/**
 * The list of tradable instruments. Engine and gateway both read it from here, so they always agree.
 *
 * <p>Milestone 1 (walking skeleton) has a single instrument. Milestone 3 replaces this with
 * 10,000 instruments generated from a fixed seed.
 */
public final class Instruments {

    private static final List<Instrument> ALL = List.of(
            new Instrument("NOVA", "Nova Robotics plc", "Technology", 10_000));

    private Instruments() {
    }

    public static List<Instrument> all() {
        return ALL;
    }
}

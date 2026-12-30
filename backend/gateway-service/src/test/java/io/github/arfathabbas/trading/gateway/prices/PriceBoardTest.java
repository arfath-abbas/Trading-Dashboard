package io.github.arfathabbas.trading.gateway.prices;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PriceBoardTest {

    private static final Instant T1 = Instant.parse("2026-12-30T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-30T10:00:01Z");

    private final PriceBoard board = new PriceBoard();

    private static InstrumentPrice price(String symbol, long last, long volume, Instant asOf) {
        return new InstrumentPrice(symbol, last, 1, volume, volume, last - 1, last + 1, asOf);
    }

    @Test
    void severalUpdatesBetweenPushesAreSentAsOneLatestRow() {
        board.apply(price("NOVA", 10_000, 5, T1));
        board.apply(price("NOVA", 10_010, 8, T1));
        board.apply(price("NOVA", 10_020, 10, T2));

        assertThat(board.drainChanges()).containsExactly(price("NOVA", 10_020, 10, T2));
    }

    @Test
    void drainingForgetsChangesUntilTheNextUpdate() {
        board.apply(price("NOVA", 10_000, 5, T1));
        board.drainChanges();

        assertThat(board.drainChanges()).isEmpty();

        board.apply(price("NOVA", 10_050, 6, T2));
        assertThat(board.drainChanges()).containsExactly(price("NOVA", 10_050, 6, T2));
    }

    @Test
    void snapshotReturnsOnlySymbolsSeenSoFar() {
        board.apply(price("NOVA", 10_000, 5, T1));

        assertThat(board.snapshot(List.of("NOVA", "ZETA"))).containsExactly(price("NOVA", 10_000, 5, T1));
    }

    @Test
    void restoredRowsDoNotOverwriteLiveOnes() {
        board.apply(price("NOVA", 10_000, 5, T2));

        board.restore(List.of(price("NOVA", 9_000, 100, T1), price("ZETA", 500, 2, T1)));

        assertThat(board.snapshot(List.of("NOVA", "ZETA")))
                .containsExactly(price("NOVA", 10_000, 5, T2), price("ZETA", 500, 2, T1));
    }
}

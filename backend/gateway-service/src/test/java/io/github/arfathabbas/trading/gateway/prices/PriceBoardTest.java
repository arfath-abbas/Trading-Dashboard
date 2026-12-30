package io.github.arfathabbas.trading.gateway.prices;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.arfathabbas.trading.contracts.TradeEvent;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;

class PriceBoardTest {

    private static final Instant T1 = Instant.parse("2026-12-30T10:00:00Z");
    private static final Instant T2 = Instant.parse("2026-12-30T10:00:01Z");

    private final PriceBoard board = new PriceBoard();

    @Test
    void severalTradesBetweenPushesAreSentAsOneLatestRow() {
        board.apply(new TradeEvent("NOVA", 1, 10_000, 5, T1));
        board.apply(new TradeEvent("NOVA", 2, 10_010, 3, T1));
        board.apply(new TradeEvent("NOVA", 3, 10_020, 2, T2));

        assertThat(board.drainChanges()).containsExactly(new PriceRow("NOVA", 10_020, 2, 10, T2));
    }

    @Test
    void drainingForgetsChangesUntilTheNextTrade() {
        board.apply(new TradeEvent("NOVA", 1, 10_000, 5, T1));
        board.drainChanges();

        assertThat(board.drainChanges()).isEmpty();

        board.apply(new TradeEvent("NOVA", 2, 10_050, 1, T2));
        assertThat(board.drainChanges()).containsExactly(new PriceRow("NOVA", 10_050, 1, 6, T2));
    }

    @Test
    void snapshotReturnsOnlySymbolsThatHaveTraded() {
        board.apply(new TradeEvent("NOVA", 1, 10_000, 5, T1));

        assertThat(board.snapshot(List.of("NOVA", "ZETA")))
                .containsExactly(new PriceRow("NOVA", 10_000, 5, 5, T1));
    }

    @Test
    void restoredRowsDoNotOverwriteLiveOnes() {
        board.apply(new TradeEvent("NOVA", 1, 10_000, 5, T2));

        board.restore(List.of(
                new PriceRow("NOVA", 9_000, 1, 100, T1),
                new PriceRow("ZETA", 500, 2, 2, T1)));

        assertThat(board.snapshot(List.of("NOVA", "ZETA"))).containsExactly(
                new PriceRow("NOVA", 10_000, 5, 5, T2),
                new PriceRow("ZETA", 500, 2, 2, T1));
    }

    @Test
    void volumeContinuesFromARestoredRow() {
        board.restore(List.of(new PriceRow("NOVA", 9_000, 1, 100, T1)));

        board.apply(new TradeEvent("NOVA", 7, 9_010, 4, T2));

        assertThat(board.snapshot(List.of("NOVA"))).containsExactly(new PriceRow("NOVA", 9_010, 4, 104, T2));
    }
}

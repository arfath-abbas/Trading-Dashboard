package io.github.arfathabbas.trading.contracts;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatIllegalArgumentException;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class ContractsTest {

    @Test
    void symbolValidationAcceptsOnlyShortUpperCaseCodes() {
        assertThat(Instrument.isValidSymbol("NOVA")).isTrue();
        assertThat(Instrument.isValidSymbol("AB12")).isTrue();
        assertThat(Instrument.isValidSymbol("nova")).isFalse();
        assertThat(Instrument.isValidSymbol("TOOLONGSYM")).isFalse();
        assertThat(Instrument.isValidSymbol("")).isFalse();
        assertThat(Instrument.isValidSymbol(null)).isFalse();
    }

    @Test
    void instrumentRejectsBadValues() {
        assertThatIllegalArgumentException().isThrownBy(() -> new Instrument("bad", "Name", "Sector", 100));
        assertThatIllegalArgumentException().isThrownBy(() -> new Instrument("OK", "Name", "Sector", 0));
    }

    @Test
    void tradeEventRejectsNonPositivePriceOrQuantity() {
        Instant now = Instant.now();
        assertThatIllegalArgumentException().isThrownBy(() -> new TradeEvent("NOVA", 1, 0, 10, now));
        assertThatIllegalArgumentException().isThrownBy(() -> new TradeEvent("NOVA", 1, 100, 0, now));
    }

    @Test
    void instrumentListHasUniqueValidSymbols() {
        assertThat(Instruments.all()).isNotEmpty();
        assertThat(Instruments.all()).extracting(Instrument::symbol).doesNotHaveDuplicates();
    }
}

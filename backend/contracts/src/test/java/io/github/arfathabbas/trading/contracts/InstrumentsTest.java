package io.github.arfathabbas.trading.contracts;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.Comparator;
import org.junit.jupiter.api.Test;

class InstrumentsTest {

    @Test
    void thereAreTenThousandInstrumentsWithUniqueValidSymbols() {
        assertThat(Instruments.all()).hasSize(10_000);
        assertThat(Instruments.all()).extracting(Instrument::symbol).doesNotHaveDuplicates()
                .allMatch(Instrument::isValidSymbol);
    }

    @Test
    void sameSeedGivesTheSameList() {
        assertThat(Instruments.generate(500, 7)).isEqualTo(Instruments.generate(500, 7));
        assertThat(Instruments.generate(500, 7)).isNotEqualTo(Instruments.generate(500, 8));
    }

    @Test
    void listIsSortedBySymbol() {
        assertThat(Instruments.all()).isSortedAccordingTo(Comparator.comparing(Instrument::symbol));
    }

    @Test
    void pricesAreBetweenOneAndFiveHundredDollarsAndSpreadAcrossTheRange() {
        assertThat(Instruments.all()).allSatisfy(i -> assertThat(i.startPriceCents()).isBetween(100L, 50_000L));
        long cheap = Instruments.all().stream().filter(i -> i.startPriceCents() < 1_000).count();
        long dear = Instruments.all().stream().filter(i -> i.startPriceCents() > 10_000).count();
        assertThat(cheap).isGreaterThan(1_000);
        assertThat(dear).isGreaterThan(1_000);
    }

    @Test
    void everySectorIsUsedAndNamesLookLikeCompanies() {
        assertThat(Instruments.all()).extracting(Instrument::sector).containsOnly(
                "Technology", "Energy", "Financials", "Healthcare", "Consumer",
                "Industrials", "Materials", "Utilities", "Telecom", "Real Estate");
        assertThat(Instruments.all()).allSatisfy(i -> assertThat(i.name()).matches("[A-Z][a-z]+ .+ (plc|Group|Holdings|Ltd|Inc)"));
    }
}

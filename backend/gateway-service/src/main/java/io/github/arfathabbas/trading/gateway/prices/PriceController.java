package io.github.arfathabbas.trading.gateway.prices;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import io.github.arfathabbas.trading.contracts.Instruments;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/prices")
class PriceController {

    private final PriceBoard board;

    PriceController(PriceBoard board) {
        this.board = board;
    }

    /**
     * The latest prices of every instrument at once, so the browser can sort and filter all
     * 10,000 rows while it only streams live updates for the rows on screen.
     *
     * <p>Compact on purpose: one array per field, in the same order as {@code GET /api/instruments}
     * (no repeated field names or symbols), about 100 KB gzipped. 0 means not known yet.
     */
    @GetMapping("/summary")
    PriceSummary summary() {
        List<Instrument> instruments = Instruments.all();
        int n = instruments.size();
        long[] last = new long[n];
        long[] bid = new long[n];
        long[] ask = new long[n];
        long[] volume = new long[n];
        for (int i = 0; i < n; i++) {
            InstrumentPrice price = board.get(instruments.get(i).symbol());
            if (price != null) {
                last[i] = price.lastPriceCents();
                bid[i] = price.bestBidCents();
                ask[i] = price.bestAskCents();
                volume[i] = price.volume();
            }
        }
        return new PriceSummary(last, bid, ask, volume);
    }

    /** Parallel arrays, one entry per instrument in instrument-list order. */
    record PriceSummary(long[] lastPriceCents, long[] bestBidCents, long[] bestAskCents, long[] volume) {
    }
}

package io.github.arfathabbas.trading.gateway;

import io.github.arfathabbas.trading.contracts.Instrument;
import io.github.arfathabbas.trading.contracts.Instruments;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/instruments")
class InstrumentController {

    /** Every tradable instrument; the browser uses it to build the market watch rows. */
    @GetMapping
    List<Instrument> all() {
        return Instruments.all();
    }
}

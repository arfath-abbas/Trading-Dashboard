package io.github.arfathabbas.trading.gateway.trading;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/** Deletes expired guest accounts with their orders and holdings (#17). */
public class GuestCleanup {

    private static final Logger log = LoggerFactory.getLogger(GuestCleanup.class);

    private final TradingService trading;

    public GuestCleanup(TradingService trading) {
        this.trading = trading;
    }

    @Scheduled(fixedDelayString = "PT10M", initialDelayString = "PT1M")
    public void deleteExpired() {
        int deleted = trading.deleteExpiredGuests();
        if (deleted > 0) {
            log.info("Deleted {} expired guest accounts", deleted);
        }
    }
}

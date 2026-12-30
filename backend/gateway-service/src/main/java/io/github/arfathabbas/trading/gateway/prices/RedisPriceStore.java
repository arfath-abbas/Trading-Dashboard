package io.github.arfathabbas.trading.gateway.prices;

import io.github.arfathabbas.trading.contracts.InstrumentPrice;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.core.JacksonException;
import tools.jackson.databind.json.JsonMapper;

/**
 * Saves the latest prices in Redis, so a restarted gateway (or a second one) can show prices
 * straight away instead of waiting for the engine's next full refresh.
 *
 * <p>Each row is a JSON string under {@code price:<symbol>}. A batch is written with one MSET and
 * read with one MGET, so each push costs one round trip however many rows changed.
 */
public class RedisPriceStore {

    static final String KEY_PREFIX = "price:";
    private static final Logger log = LoggerFactory.getLogger(RedisPriceStore.class);

    private final StringRedisTemplate redis;
    private final JsonMapper json;

    public RedisPriceStore(StringRedisTemplate redis, JsonMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public void saveAll(Collection<InstrumentPrice> rows) {
        if (rows.isEmpty()) {
            return;
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (InstrumentPrice row : rows) {
            values.put(KEY_PREFIX + row.symbol(), json.writeValueAsString(row));
        }
        redis.opsForValue().multiSet(values);
    }

    /**
     * Reads the saved rows. Rows that can't be read (e.g. saved by an older version in a different
     * shape) are skipped; the engine's next full refresh replaces them.
     */
    public List<InstrumentPrice> loadAll(Collection<String> symbols) {
        if (symbols.isEmpty()) {
            return List.of();
        }
        List<String> keys = symbols.stream().map(s -> KEY_PREFIX + s).toList();
        List<String> values = redis.opsForValue().multiGet(keys);
        List<InstrumentPrice> rows = new ArrayList<>();
        int skipped = 0;
        if (values != null) {
            for (String value : values) {
                if (value == null) {
                    continue;
                }
                try {
                    rows.add(json.readValue(value, InstrumentPrice.class));
                } catch (JacksonException e) {
                    skipped++;
                }
            }
        }
        if (skipped > 0) {
            log.info("Skipped {} saved prices that could not be read", skipped);
        }
        return rows;
    }
}

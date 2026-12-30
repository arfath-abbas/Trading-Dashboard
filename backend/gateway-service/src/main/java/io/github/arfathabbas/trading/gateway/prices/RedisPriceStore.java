package io.github.arfathabbas.trading.gateway.prices;

import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import org.springframework.data.redis.core.StringRedisTemplate;
import tools.jackson.databind.json.JsonMapper;

/**
 * Saves the latest {@link PriceRow}s in Redis, so a restarted gateway (or a second one) can show
 * prices straight away instead of waiting for the next trade.
 *
 * <p>Each row is a JSON string under {@code price:<symbol>}. A batch is written with one MSET and
 * read with one MGET, so each push costs one round trip however many rows changed.
 */
public class RedisPriceStore {

    static final String KEY_PREFIX = "price:";

    private final StringRedisTemplate redis;
    private final JsonMapper json;

    public RedisPriceStore(StringRedisTemplate redis, JsonMapper json) {
        this.redis = redis;
        this.json = json;
    }

    public void saveAll(Collection<PriceRow> rows) {
        if (rows.isEmpty()) {
            return;
        }
        Map<String, String> values = new LinkedHashMap<>();
        for (PriceRow row : rows) {
            values.put(KEY_PREFIX + row.symbol(), json.writeValueAsString(row));
        }
        redis.opsForValue().multiSet(values);
    }

    public List<PriceRow> loadAll(Collection<String> symbols) {
        if (symbols.isEmpty()) {
            return List.of();
        }
        List<String> keys = symbols.stream().map(s -> KEY_PREFIX + s).toList();
        List<String> values = redis.opsForValue().multiGet(keys);
        List<PriceRow> rows = new ArrayList<>();
        if (values != null) {
            values.stream().filter(Objects::nonNull).forEach(v -> rows.add(json.readValue(v, PriceRow.class)));
        }
        return rows;
    }
}

package io.github.arfathabbas.trading.engineservice;

import io.github.arfathabbas.trading.contracts.Instrument;
import java.time.Duration;
import java.util.List;
import java.util.Random;
import java.util.function.BiConsumer;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.scheduling.annotation.Scheduled;

/**
 * Makes up sector news (#15): about once per {@code engine.bots.news-interval} on average, one
 * sector gets good or bad news and all its instruments move together by up to
 * {@code engine.bots.news-max-move}. Checked once a second with a matching chance, so the gaps
 * between news are irregular, as in real life. Seeded, so a run's news can be repeated.
 */
public class NewsDesk {

    private static final Logger log = LoggerFactory.getLogger(NewsDesk.class);

    private final BiConsumer<String, Double> announce;
    private final List<String> sectors;
    private final Random random;
    private final double chancePerSecond;
    private final double maxMove;

    /** @param announce sends (sector, move) to the engine, e.g. {@code engine::announce} */
    public NewsDesk(BiConsumer<String, Double> announce, List<Instrument> instruments, EngineProperties.Bots bots) {
        this.announce = announce;
        this.sectors = instruments.stream().map(Instrument::sector).distinct().sorted().toList();
        this.random = new Random(bots.seed() + 1_000);
        Duration interval = bots.newsInterval();
        this.chancePerSecond = interval == null || interval.isZero() ? 0 : Math.min(1, 1.0 / interval.toSeconds());
        this.maxMove = bots.newsMaxMove();
    }

    @Scheduled(fixedRate = 1_000, initialDelay = 5_000)
    public void maybePublish() {
        if (chancePerSecond > 0 && random.nextDouble() < chancePerSecond) {
            publish();
        }
    }

    /** One news event now: a random sector moves by 30–100% of the largest move, up or down. */
    void publish() {
        String sector = sectors.get(random.nextInt(sectors.size()));
        double size = maxMove * (0.3 + 0.7 * random.nextDouble());
        double move = random.nextBoolean() ? size : -size;
        log.info("News: {} {}{}%", sector, move > 0 ? "+" : "", Math.round(move * 1000) / 10.0);
        announce.accept(sector, move);
    }
}

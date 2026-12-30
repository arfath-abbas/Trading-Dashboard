package io.github.arfathabbas.trading.engineservice;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Bot settings ({@code engine.bot.*}).
 *
 * @param enabled   whether the bot places orders
 * @param interval  time between ticks; each tick places one order per instrument
 * @param seed      random seed, so a run's orders can be repeated
 */
@ConfigurationProperties("engine.bot")
public record BotProperties(boolean enabled, Duration interval, long seed) {
}

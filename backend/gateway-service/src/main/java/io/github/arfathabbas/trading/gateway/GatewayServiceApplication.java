package io.github.arfathabbas.trading.gateway;

import java.util.TimeZone;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class GatewayServiceApplication {

    static {
        // Always run in UTC, whatever the host's zone. The Postgres driver sends the JVM's zone to
        // the database, and PostgreSQL 18 rejects legacy names some JVMs report (e.g. "Asia/Calcutta").
        // In a static block so it also applies in tests, which load this class but don't call main.
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"));
    }

    public static void main(String[] args) {
        SpringApplication.run(GatewayServiceApplication.class, args);
    }
}

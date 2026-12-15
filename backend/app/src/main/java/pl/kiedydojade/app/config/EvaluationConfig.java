package pl.kiedydojade.app.config;

import java.time.LocalDate;
import java.util.Arrays;
import java.util.List;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Profile;
import org.springframework.core.env.Environment;
import org.springframework.jdbc.core.JdbcTemplate;
import pl.kiedydojade.adapter.db.forecast.JdbcMeasuredTrips;
import pl.kiedydojade.adapter.db.forecast.JdbcSegmentHistory;
import pl.kiedydojade.core.config.KiedyProperties;

/**
 * The one-off backtest of the forecast: {@code java -jar app.jar --kiedy.evaluate.from=2026-12-08 --kiedy.evaluate.to=2026-12-14}.
 * Like the backfill it starts only the database (no web server, jobs, migrations or API keys), only reads, prints
 * the report to the log and exits. Optional: {@code --kiedy.evaluate.lines=134,326} (default: all lines).
 */
@Configuration
@Profile("evaluate")
@EnableAutoConfiguration
@EnableConfigurationProperties(KiedyProperties.class)
public class EvaluationConfig {
    /** Runs the backtest described by the command line and returns; the caller then ends the process. */
    public static void run(String[] args) {
        new SpringApplicationBuilder(EvaluationConfig.class)
                .web(WebApplicationType.NONE)
                .profiles("evaluate")
                .properties("spring.flyway.enabled=false")   // never change the schema from here
                .run(args)
                .close();
    }

    /** Whether the command line asks for a backtest. */
    public static boolean requested(String[] args) {
        return Arrays.stream(args).anyMatch(a -> a.startsWith("--kiedy.evaluate.from="));
    }

    @Bean
    EvaluationRunner evaluationRunner(KiedyProperties p, JdbcTemplate jdbc, Environment env) {
        LocalDate from = LocalDate.parse(env.getRequiredProperty("kiedy.evaluate.from"));
        LocalDate to = env.containsProperty("kiedy.evaluate.to")
                ? LocalDate.parse(env.getRequiredProperty("kiedy.evaluate.to")) : from;
        String lines = env.getProperty("kiedy.evaluate.lines", "");
        List<String> only = lines.isBlank() ? List.of() : Arrays.stream(lines.split(",")).map(String::trim).toList();
        return new EvaluationRunner(new JdbcMeasuredTrips(jdbc), new JdbcSegmentHistory(jdbc), p.forecastSettings(),
                from, to, only);
    }
}

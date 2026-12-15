package pl.kiedydojade.app;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;
import pl.kiedydojade.app.config.BackfillConfig;
import pl.kiedydojade.app.config.EvaluationConfig;

/**
 * The runnable application: starts Spring Boot over all modules ({@code domain}, {@code core}, {@code adapter}).
 * Its configuration is external: {@code application.yml} next to this class, overridden by environment variables,
 * {@code .env} or command-line arguments; {@code config} wires the objects.
 */
@SpringBootApplication(scanBasePackages = KiedyApplication.ROOT)
@ConfigurationPropertiesScan(KiedyApplication.ROOT)
@EnableScheduling
public class KiedyApplication {
    /** Components live in every module, not just under {@code app}. */
    static final String ROOT = "pl.kiedydojade";

    public static void main(String[] args) {
        if (BackfillConfig.requested(args)) {   // one-off job, not the app
            BackfillConfig.run(args);
            return;
        }
        if (EvaluationConfig.requested(args)) {   // one-off forecast backtest, not the app
            EvaluationConfig.run(args);
            return;
        }
        SpringApplication.run(KiedyApplication.class, args);
    }
}

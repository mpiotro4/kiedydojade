package pl.kiedydojade;

import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.boot.context.properties.ConfigurationPropertiesScan;
import org.springframework.scheduling.annotation.EnableScheduling;

@SpringBootApplication
@ConfigurationPropertiesScan
@EnableScheduling
public class KiedyApplication {
    public static void main(String[] args) {
        if (pl.kiedydojade.config.BackfillConfig.requested(args)) {   // one-off job, not the app
            pl.kiedydojade.config.BackfillConfig.run(args);
            return;
        }
        SpringApplication.run(KiedyApplication.class, args);
    }
}

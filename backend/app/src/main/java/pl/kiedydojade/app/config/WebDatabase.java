package pl.kiedydojade.app.config;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import java.time.Duration;
import org.springframework.jdbc.core.JdbcTemplate;

/**
 * The connections page requests read through: a small pool of its own, apart from Spring's (the poll, the nightly
 * jobs, the migrations), so a burst of page requests cannot take the connections the collection needs. Every query
 * on it is cancelled after {@code statementTimeout}. Not a {@code DataSource} bean, so Spring's own stays the only one.
 */
final class WebDatabase implements AutoCloseable {
    private final HikariDataSource pool;
    private final JdbcTemplate jdbc;

    WebDatabase(String url, String user, String password, int size, Duration statementTimeout) {
        var config = new HikariConfig();
        config.setPoolName("web");
        config.setJdbcUrl(url);
        config.setUsername(user);
        config.setPassword(password);
        config.setMaximumPoolSize(size);
        config.setMinimumIdle(1);
        config.setReadOnly(true);
        config.setConnectionTimeout(Duration.ofSeconds(5).toMillis());   // a page waits this long for a free connection
        config.setConnectionInitSql("SET statement_timeout = " + statementTimeout.toMillis());
        this.pool = new HikariDataSource(config);
        this.jdbc = new JdbcTemplate(pool);
    }

    JdbcTemplate jdbc() {
        return jdbc;
    }

    @Override
    public void close() {
        pool.close();
    }
}

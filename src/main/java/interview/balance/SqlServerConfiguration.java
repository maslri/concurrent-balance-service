package interview.balance;

import javax.sql.DataSource;

import com.zaxxer.hikari.HikariConfig;
import com.zaxxer.hikari.HikariDataSource;
import org.flywaydb.core.Flyway;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.DependsOn;
import org.springframework.context.annotation.Profile;
import org.springframework.jdbc.core.JdbcTemplate;

@Configuration(proxyBeanMethods = false)
@Profile("db")
class SqlServerConfiguration {

    @Bean(destroyMethod = "close")
    HikariDataSource dataSource(
            @Value("${balance.db.url}") String url,
            @Value("${balance.db.user}") String user,
            @Value("${balance.db.password}") String password) {
        HikariConfig config = new HikariConfig();
        config.setJdbcUrl(url);
        config.setUsername(user);
        config.setPassword(password);
        return new HikariDataSource(config);
    }

    @Bean(initMethod = "migrate")
    Flyway flyway(DataSource dataSource) {
        return Flyway.configure().dataSource(dataSource).load();
    }

    @Bean
    @DependsOn("flyway")
    BalanceService sqlServerBalanceService(DataSource dataSource,
            @Value("${balance.db.seed-demo:false}") boolean seedDemo) {
        if (seedDemo) {
            JdbcTemplate jdbc = new JdbcTemplate(dataSource);
            insertDemoAccount(jdbc, "A", 1000L);
            insertDemoAccount(jdbc, "B", 500L);
        }
        return new SqlServerBalanceService(dataSource);
    }

    private static void insertDemoAccount(JdbcTemplate jdbc, String accountId, long balance) {
        jdbc.update("""
                INSERT INTO dbo.accounts (account_id, balance)
                SELECT ?, ?
                WHERE NOT EXISTS (
                    SELECT 1 FROM dbo.accounts WITH (UPDLOCK, HOLDLOCK) WHERE account_id = ?
                )
                """, accountId, balance, accountId);
    }
}

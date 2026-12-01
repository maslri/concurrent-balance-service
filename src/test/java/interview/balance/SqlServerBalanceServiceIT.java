package interview.balance;

import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.testcontainers.mssqlserver.MSSQLServerContainer;

@ActiveProfiles({"db", "mcp"})
class SqlServerBalanceServiceIT extends DatabaseBalanceServiceTests {
    private static final MSSQLServerContainer DATABASE = new MSSQLServerContainer(
            "mcr.microsoft.com/mssql/server:2022-latest").acceptLicense()
            .withInitScript("create-sqlserver-test-database.sql");

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) {
        DATABASE.start();
        registry.add("spring.datasource.url", () -> DATABASE.getJdbcUrl() + ";databaseName=balance_it");
        registry.add("spring.datasource.username", DATABASE::getUsername);
        registry.add("spring.datasource.password", DATABASE::getPassword);
    }

    @Override
    void stopContainer() {
        DATABASE.stop();
    }
}

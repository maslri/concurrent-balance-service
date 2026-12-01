package interview.balance;

import java.sql.DriverManager;
import java.sql.SQLException;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import javax.sql.DataSource;

import interview.balance.exception.BalanceOverflowException;
import interview.balance.exception.InsufficientFundsException;
import interview.balance.exception.TransactionConflictException;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.datasource.DriverManagerDataSource;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.context.DynamicPropertyRegistry;
import org.springframework.test.context.DynamicPropertySource;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.testcontainers.mssqlserver.MSSQLServerContainer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles({"db", "mcp"})
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
class SqlServerBalanceServiceIT {
    private static final MSSQLServerContainer SQL_SERVER = new MSSQLServerContainer(
            "mcr.microsoft.com/mssql/server:2022-latest").acceptLicense();

    @Autowired private BalanceService service;
    @Autowired private DataSource dataSource;
    @Autowired private MockMvc mockMvc;
    private JdbcTemplate jdbc;

    @DynamicPropertySource
    static void databaseProperties(DynamicPropertyRegistry registry) throws SQLException {
        SQL_SERVER.start();
        try (var connection = DriverManager.getConnection(SQL_SERVER.getJdbcUrl(),
                     SQL_SERVER.getUsername(), SQL_SERVER.getPassword());
             var statement = connection.createStatement()) {
            statement.execute("CREATE DATABASE balance_it");
        }
        registry.add("balance.db.url", SqlServerBalanceServiceIT::databaseUrl);
        registry.add("balance.db.user", SQL_SERVER::getUsername);
        registry.add("balance.db.password", SQL_SERVER::getPassword);
    }

    @AfterAll
    static void stopDatabase() {
        SQL_SERVER.stop();
    }

    @BeforeEach
    void resetDemoAccounts() {
        jdbc = new JdbcTemplate(dataSource);
        jdbc.update("DELETE FROM dbo.transactions");
        jdbc.update("DELETE FROM dbo.accounts");
        jdbc.update("INSERT INTO dbo.accounts (account_id, balance) VALUES ('A', 1000), ('B', 500)");
    }

    @Test
    void restAndMcpReadTheDatabaseBalance() throws Exception {
        service.credit("A", 200, "http-read");
        mockMvc.perform(get("/api/v1/accounts/A/balance"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(1200));

        callMcpTool("get_balance", "{\"accountId\":\"A\"}")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.balance").value("1200"));
    }

    @Test
    void concurrentMcpTransferRetriesApplyOnceOnSqlServer() throws Exception {
        String arguments = """
                {"sourceAccountId":"A","destinationAccountId":"B","amount":"200","transactionId":"sql-mcp-transfer"}
                """;
        Callable<Void> transfer = () -> {
            callMcpTool("transfer", arguments)
                    .andExpect(status().isOk())
                    .andExpect(jsonPath("$.result.structuredContent.status").value("ok"));
            return null;
        };
        concurrently(transfer, transfer);

        assertEquals(800L, service.getBalance("A"));
        assertEquals(700L, service.getBalance("B"));
        assertEquals(1, transactionCount());
    }

    private ResultActions callMcpTool(String name, String arguments) throws Exception {
        return mockMvc.perform(post("/mcp")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                .header("MCP-Protocol-Version", "2025-03-26")
                .content("""
                        {"jsonrpc":"2.0","id":1,"method":"tools/call","params":{
                            "name":"%s","arguments":%s
                        }}
                        """.formatted(name, arguments)));
    }

    @Test
    void demoSeedAddsMissingAccountsAndPreservesExistingBalances() {
        service.credit("A", 200, "before-restart");
        jdbc.update("DELETE FROM dbo.accounts WHERE account_id = 'B'");

        BalanceService recreated = new SqlServerConfiguration().sqlServerBalanceService(dataSource, true);
        recreated.credit("A", 200, "before-restart");

        assertEquals(1200L, recreated.getBalance("A"));
        assertEquals(500L, recreated.getBalance("B"));
        assertEquals(1, transactionCount());
    }

    @Test
    void balancesAndRetryHistorySurviveRecreatingTheService() {
        service.transfer("A", "B", 200, "transfer");

        BalanceService recreated = independentService();
        recreated.transfer("A", "B", 200, "transfer");

        assertEquals(800L, recreated.getBalance("A"));
        assertEquals(700L, recreated.getBalance("B"));
        assertEquals(1, transactionCount());
    }

    @Test
    void twoInstancesApplyConcurrentRetriesOnce() throws Exception {
        BalanceService second = independentService();
        concurrently(() -> {
            service.credit("A", 200, "same-id");
            return null;
        }, () -> {
            second.credit("A", 200, "same-id");
            return null;
        });

        assertEquals(1200L, service.getBalance("A"));
        assertEquals(1, transactionCount());
    }

    @Test
    void disjointAccountsCannotBothClaimTheSameTransactionId() throws Exception {
        BalanceService second = independentService();
        Results<Boolean> results = concurrently(
                () -> creditWithSharedId(service, "A"),
                () -> creditWithSharedId(second, "B"));

        assertNotEquals(results.first(), results.second());
        assertEquals(results.first() ? 1200L : 1000L, service.getBalance("A"));
        assertEquals(results.second() ? 700L : 500L, service.getBalance("B"));
        assertEquals(1, transactionCount());
    }

    @Test
    void competingDebitsCannotBothSpendTheSameBalance() throws Exception {
        BalanceService second = independentService();
        Results<Boolean> results = concurrently(() -> debit(service, "debit-1"),
                () -> debit(second, "debit-2"));

        assertNotEquals(results.first(), results.second());
        assertEquals(300L, service.getBalance("A"));
        assertEquals(1, transactionCount());
    }

    @Test
    void competingTransfersInOppositeDirectionsComplete() throws Exception {
        BalanceService second = independentService();
        concurrently(() -> {
            service.transfer("A", "B", 200, "out");
            return null;
        }, () -> {
            second.transfer("B", "A", 200, "in");
            return null;
        });

        assertEquals(1000L, service.getBalance("A"));
        assertEquals(500L, service.getBalance("B"));
        assertEquals(2, transactionCount());
    }

    @Test
    void aFailedDebitDoesNotReserveItsId() {
        assertThrows(InsufficientFundsException.class, () -> service.debit("A", 1200, "debit"));
        assertEquals(0, transactionCount());
        service.credit("A", 500, "fund");
        service.debit("A", 1200, "debit");
        assertEquals(300L, service.getBalance("A"));
    }

    @Test
    void overflowLeavesBothBalancesAndTheTransactionHistoryIntact() {
        jdbc.update("UPDATE dbo.accounts SET balance = ? WHERE account_id = 'B'", Long.MAX_VALUE);
        assertThrows(BalanceOverflowException.class, () -> service.transfer("A", "B", 200, "overflow"));
        assertEquals(1000L, service.getBalance("A"));
        assertEquals(Long.MAX_VALUE, service.getBalance("B"));
        assertEquals(0, transactionCount());
    }

    @Test
    void failureOnTheSecondUpdateRollsBackTheFirstUpdateAndTheTransactionRecord() {
        jdbc.execute("""
                CREATE TRIGGER dbo.fail_destination_update ON dbo.accounts AFTER UPDATE AS
                BEGIN
                    IF EXISTS (SELECT 1 FROM inserted WHERE account_id = N'B')
                        THROW 51000, 'Injected destination write failure', 1;
                END
                """);
        try {
            assertThrows(DataAccessException.class, () -> service.transfer("A", "B", 200, "failed-write"));
            assertEquals(1000L, service.getBalance("A"));
            assertEquals(500L, service.getBalance("B"));
            assertEquals(0, transactionCount());
        } finally {
            jdbc.execute("DROP TRIGGER dbo.fail_destination_update");
        }
    }

    private int transactionCount() {
        return jdbc.queryForObject("SELECT COUNT(*) FROM dbo.transactions", Integer.class);
    }

    private static BalanceService independentService() {
        return new SqlServerBalanceService(new DriverManagerDataSource(databaseUrl(),
                SQL_SERVER.getUsername(), SQL_SERVER.getPassword()));
    }

    private static String databaseUrl() {
        return SQL_SERVER.getJdbcUrl() + ";databaseName=balance_it";
    }

    private static boolean debit(BalanceService service, String id) {
        try {
            service.debit("A", 700, id);
            return true;
        } catch (InsufficientFundsException insufficient) {
            return false;
        }
    }

    private static boolean creditWithSharedId(BalanceService service, String account) {
        try {
            service.credit(account, 200, "disjoint-id");
            return true;
        } catch (TransactionConflictException conflict) {
            return false;
        }
    }

    private record Results<T>(T first, T second) {
    }

    private static <T> Results<T> concurrently(Callable<T> first, Callable<T> second) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(2, Thread.ofPlatform().daemon().factory());
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);
        try {
            Future<T> left = executor.submit(() -> awaitStart(ready, start, first));
            Future<T> right = executor.submit(() -> awaitStart(ready, start, second));
            assertTrue(ready.await(5, TimeUnit.SECONDS));
            start.countDown();
            return new Results<>(left.get(15, TimeUnit.SECONDS), right.get(15, TimeUnit.SECONDS));
        } finally {
            executor.shutdownNow();
        }
    }

    private static <T> T awaitStart(CountDownLatch ready, CountDownLatch start, Callable<T> task)
            throws Exception {
        ready.countDown();
        start.await();
        return task.call();
    }
}

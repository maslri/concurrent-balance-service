package interview.balance;

import java.util.Arrays;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;

import interview.balance.exception.BalanceOverflowException;
import interview.balance.exception.InsufficientFundsException;
import interview.balance.exception.TransactionConflictException;
import jakarta.persistence.EntityManager;
import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.TestInstance;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.Environment;
import org.springframework.dao.DataAccessException;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.support.TransactionTemplate;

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
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_CLASS)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
abstract class DatabaseBalanceServiceTests {
    @Autowired private BalanceService service;
    @Autowired private EntityManager entities;
    @Autowired private PlatformTransactionManager transactionManager;
    @Autowired private Environment environment;
    @Autowired private MockMvc mockMvc;

    private TransactionTemplate transactions;
    private ConfigurableApplicationContext secondContext;

    @BeforeAll
    void startIndependentApplication() {
        transactions = new TransactionTemplate(transactionManager);
        secondContext = newServiceContext(false);
    }

    @AfterAll
    void stopIndependentApplication() {
        if (secondContext != null) {
            secondContext.close();
        }
        stopContainer();
    }

    abstract void stopContainer();

    @BeforeEach
    void resetDemoAccounts() {
        transactions.executeWithoutResult(status -> {
            entities.createQuery("delete from TransactionEntity").executeUpdate();
            entities.createQuery("delete from AccountEntity").executeUpdate();
            entities.createQuery("insert into AccountEntity (id, balance) values ('A', 1000L), ('B', 500L)")
                    .executeUpdate();
        });
    }

    private ConfigurableApplicationContext newServiceContext(boolean seedDemo) {
        String profiles = String.join(",", Arrays.stream(environment.getActiveProfiles())
                .filter(profile -> !profile.equals("mcp") && !profile.equals("inmemory")).toList());
        return new SpringApplicationBuilder(BalanceApplication.class).web(WebApplicationType.NONE).run(
                "--spring.profiles.active=" + profiles,
                "--spring.datasource.url=" + environment.getRequiredProperty("spring.datasource.url"),
                "--spring.datasource.username=" + environment.getRequiredProperty("spring.datasource.username"),
                "--spring.datasource.password=" + environment.getRequiredProperty("spring.datasource.password"),
                "--balance.db.seed-demo=" + seedDemo);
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
    void concurrentMcpTransferRetriesApplyOnceOnDatabase() throws Exception {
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
        execute("delete from AccountEntity where id = 'B'");

        try (ConfigurableApplicationContext seeded = newServiceContext(true)) {
            BalanceService recreated = seeded.getBean(BalanceService.class);
            recreated.credit("A", 200, "before-restart");

            assertEquals(1200L, recreated.getBalance("A"));
            assertEquals(500L, recreated.getBalance("B"));
            assertEquals(1, transactionCount());
        }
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
        execute("update AccountEntity set balance = " + Long.MAX_VALUE + "L where id = 'B'");
        assertThrows(BalanceOverflowException.class, () -> service.transfer("A", "B", 200, "overflow"));
        assertEquals(1000L, service.getBalance("A"));
        assertEquals(Long.MAX_VALUE, service.getBalance("B"));
        assertEquals(0, transactionCount());
    }

    @Test
    void failureOnTheSecondUpdateRollsBackTheFirstUpdateAndTheTransactionRecord() {
        executeSchemaChange("""
                ALTER TABLE accounts ADD CONSTRAINT ck_test_destination_balance
                CHECK (account_id <> 'B' OR balance <= 500)
                """);
        try {
            assertThrows(DataAccessException.class, () -> service.transfer("A", "B", 200, "failed-write"));
            assertEquals(1000L, service.getBalance("A"));
            assertEquals(500L, service.getBalance("B"));
            assertEquals(0, transactionCount());
        } finally {
            executeSchemaChange("ALTER TABLE accounts DROP CONSTRAINT ck_test_destination_balance");
        }
    }

    private long transactionCount() {
        return transactions.execute(status -> entities.createQuery(
                "select count(t) from TransactionEntity t", Long.class).getSingleResult());
    }

    private BalanceService independentService() {
        return secondContext.getBean(BalanceService.class);
    }

    private void execute(String jpql) {
        transactions.executeWithoutResult(status -> entities.createQuery(jpql).executeUpdate());
    }

    private void executeSchemaChange(String ddl) {
        transactions.executeWithoutResult(status -> entities.createNativeQuery(ddl).executeUpdate());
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

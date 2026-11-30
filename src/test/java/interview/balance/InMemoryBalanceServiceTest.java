package interview.balance;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.function.IntConsumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class InMemoryBalanceServiceTest {

    @Test
    void operationsUpdateOnlyTheSpecifiedAccount() {
        BalanceService service = new InMemoryBalanceService(
                Map.of("A", 1000L, "B", 500L)
        );

        service.debit("A", 700L, "tx-1");
        assertEquals(300L, service.getBalance("A"));
        assertEquals(500L, service.getBalance("B"));

        service.credit("B", 200L, "tx-2");
        assertEquals(700L, service.getBalance("B"));
        assertEquals(300L, service.getBalance("A"));
    }

    @Test
    void rejectsAnUnknownAccount() {
        BalanceService service = new InMemoryBalanceService(Map.of("A", 1000L));

        assertThrows(IllegalArgumentException.class,
                () -> service.debit("missing", 100L, "tx-1"));
        assertEquals(1000L, service.getBalance("A"));
    }

    @Test
    void transferMovesMoneyInTheRequestedDirection() {
        BalanceService service = new InMemoryBalanceService(
                Map.of("A", 1000L, "B", 500L)
        );

        service.transfer("B", "A", 200L, "tx-1");

        assertEquals(1200L, service.getBalance("A"));
        assertEquals(300L, service.getBalance("B"));
    }

    @Test
    void transferLeavesBothBalancesUnchangedWhenDestinationOverflows() {
        BalanceService service = new InMemoryBalanceService(
                Map.of("A", 1000L, "B", Long.MAX_VALUE)
        );

        assertThrows(ArithmeticException.class,
                () -> service.transfer("A", "B", 200L, "tx-1"));

        assertEquals(1000L, service.getBalance("A"));
        assertEquals(Long.MAX_VALUE, service.getBalance("B"));
    }

    @Test
    void oppositeTransfersCompleteAndPreserveBalances() throws Exception {
        BalanceService service = new InMemoryBalanceService(
                Map.of("A", 1000L, "B", 500L)
        );

        ExecutorService executor = Executors.newFixedThreadPool(
                2, Thread.ofPlatform().daemon().factory()
        );
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            Future<Void> fromAToB = executor.submit(() -> {
                ready.countDown();
                start.await();

                for (int i = 0; i < 100; i++) {
                    service.transfer("A", "B", 1L, "a-to-b-" + i);
                }
                return null;
            });

            Future<Void> fromBToA = executor.submit(() -> {
                ready.countDown();
                start.await();

                for (int i = 0; i < 100; i++) {
                    service.transfer("B", "A", 1L, "b-to-a-" + i);
                }
                return null;
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS), "Workers did not become ready");
            start.countDown();

            fromAToB.get(5, TimeUnit.SECONDS);
            fromBToA.get(5, TimeUnit.SECONDS);

            assertEquals(1000L, service.getBalance("A"));
            assertEquals(500L, service.getBalance("B"));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void retryingSuccessfulCreditWithSameTransactionIdDoesNotCreditAgain() {
        BalanceService service = new InMemoryBalanceService(
                Map.of("A", 1000L)
        );

        service.credit("A", 200L, "tx-1");
        assertEquals(1200L, service.getBalance("A"));

        service.credit("A", 200L, "tx-1");
        assertEquals(1200L, service.getBalance("A"));
    }

    @Test
    void concurrentRetriesWithSameTransactionIdCreditOnlyOnce() throws Exception {
        BalanceService service = new InMemoryBalanceService(Map.of("A", 1000L));
        ExecutorService executor = Executors.newFixedThreadPool(
                2, Thread.ofPlatform().daemon().factory()
        );
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        try {
            Future<Void> first = executor.submit(() -> {
                ready.countDown();
                start.await();
                service.credit("A", 200L, "tx-1");
                return null;
            });

            Future<Void> second = executor.submit(() -> {
                ready.countDown();
                start.await();
                service.credit("A", 200L, "tx-1");
                return null;
            });

            assertTrue(ready.await(5, TimeUnit.SECONDS), "Workers did not become ready");
            start.countDown();

            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);

            assertEquals(1200L, service.getBalance("A"));
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void rejectsSameTransactionIdWithDifferentAmount() {
        BalanceService service = new InMemoryBalanceService(Map.of("A", 1000L));

        service.credit("A", 200L, "tx-1");

        assertThrows(IllegalArgumentException.class,
                () -> service.credit("A", 300L, "tx-1"));
        assertEquals(1200L, service.getBalance("A"));

        service.credit("A", 200L, "tx-1");
        assertEquals(1200L, service.getBalance("A"));
    }

    @Test
    void failedDebitCanBeRetriedAndSuccessfulDebitAppliesOnlyOnce() {
        BalanceService service = new InMemoryBalanceService(Map.of("A", 1000L));

        assertThrows(IllegalStateException.class,
                () -> service.debit("A", 1200L, "tx-debit"));
        assertEquals(1000L, service.getBalance("A"));

        service.credit("A", 500L, "tx-credit");

        service.debit("A", 1200L, "tx-debit");
        assertEquals(300L, service.getBalance("A"));

        service.debit("A", 1200L, "tx-debit");
        assertEquals(300L, service.getBalance("A"));
    }

    @Test
    void retryingSuccessfulTransferDoesNotMoveMoneyAgain() {
        BalanceService service = new InMemoryBalanceService(
                Map.of("A", 1000L, "B", 500L)
        );

        service.transfer("A", "B", 200L, "tx-transfer");
        assertEquals(800L, service.getBalance("A"));
        assertEquals(700L, service.getBalance("B"));

        service.transfer("A", "B", 200L, "tx-transfer");
        assertEquals(800L, service.getBalance("A"));
        assertEquals(700L, service.getBalance("B"));
    }

    private static void runSameRequestConcurrently(Runnable request) throws Exception {
        ExecutorService executor = Executors.newFixedThreadPool(
                2, Thread.ofPlatform().daemon().factory()
        );
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Callable<Void> worker = () -> {
            ready.countDown();
            start.await();
            request.run();
            return null;
        };

        try {
            Future<Void> first = executor.submit(worker);
            Future<Void> second = executor.submit(worker);

            assertTrue(ready.await(5, TimeUnit.SECONDS), "Workers did not become ready");
            start.countDown();

            first.get(5, TimeUnit.SECONDS);
            second.get(5, TimeUnit.SECONDS);
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void concurrentRetriesWithSameTransactionIdDebitOnlyOnce() throws Exception {
        BalanceService service = new InMemoryBalanceService(Map.of("A", 1000L));

        runSameRequestConcurrently(() -> service.debit("A", 200L, "tx-debit"));

        assertEquals(800L, service.getBalance("A"));
    }

    @Test
    void concurrentRetriesWithSameTransactionIdTransferOnlyOnce() throws Exception {
        BalanceService service = new InMemoryBalanceService(
                Map.of("A", 1000L, "B", 500L)
        );

        runSameRequestConcurrently(
                () -> service.transfer("A", "B", 200L, "tx-transfer")
        );

        assertEquals(800L, service.getBalance("A"));
        assertEquals(700L, service.getBalance("B"));
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L})
    void transferRejectsNonPositiveAmount(long amount) {
        BalanceService service = new InMemoryBalanceService(
                Map.of("A", 1000L, "B", 500L)
        );

        assertThrows(IllegalArgumentException.class,
                () -> service.transfer("A", "B", amount, "tx-1"));

        assertEquals(1000L, service.getBalance("A"));
        assertEquals(500L, service.getBalance("B"));
    }

    @Test
    void transferRejectsSameSourceAndDestination() {
        BalanceService service = new InMemoryBalanceService(Map.of("A", 1000L));

        assertThrows(IllegalArgumentException.class,
                () -> service.transfer("A", "A", 200L, "tx-1"));

        assertEquals(1000L, service.getBalance("A"));
    }

    @Test
    void transferLeavesBothBalancesUnchangedWhenSourceHasInsufficientFunds() {
        BalanceService service = new InMemoryBalanceService(
                Map.of("A", 1000L, "B", 500L)
        );

        assertThrows(IllegalStateException.class,
                () -> service.transfer("A", "B", 1200L, "tx-1"));

        assertEquals(1000L, service.getBalance("A"));
        assertEquals(500L, service.getBalance("B"));
    }

    @Test
    void concurrentOperationsWithDistinctIdsPreserveAllBalanceChanges() throws Exception {
        BalanceService service = new InMemoryBalanceService(
                Map.of("A", 1000L, "B", 500L)
        );

        List<IntConsumer> operations = List.of(
                i -> service.credit("A", 5L, "credit-" + i),
                i -> service.debit("A", 2L, "debit-" + i),
                i -> service.transfer("A", "B", 1L, "transfer-" + i)
        );

        ExecutorService executor = Executors.newFixedThreadPool(
                operations.size(), Thread.ofPlatform().daemon().factory()
        );
        CountDownLatch ready = new CountDownLatch(operations.size());
        CountDownLatch start = new CountDownLatch(1);

        try {
            List<Future<Void>> results = new ArrayList<>();

            for (IntConsumer operation : operations) {
                results.add(executor.submit(() -> {
                    ready.countDown();
                    start.await();

                    for (int i = 0; i < 100; i++) {
                        operation.accept(i);
                    }
                    return null;
                }));
            }

            assertTrue(ready.await(5, TimeUnit.SECONDS), "Workers did not become ready");
            start.countDown();

            for (Future<Void> result : results) {
                result.get(5, TimeUnit.SECONDS);
            }

            assertEquals(1200L, service.getBalance("A"));
            assertEquals(600L, service.getBalance("B"));
        } finally {
            executor.shutdownNow();
        }
    }

}

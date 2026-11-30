package interview.balance;

import java.util.concurrent.Callable;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.ExecutionException;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.TimeoutException;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertTrue;
import org.junit.jupiter.api.Test;

class AccountTest {

    @Test
    void onlyOneOfTwoConcurrentDebitsSucceeds() throws Exception {
        Account account = new Account(1000L);
        ExecutorService executor = Executors.newFixedThreadPool(2);
        CountDownLatch ready = new CountDownLatch(2);
        CountDownLatch start = new CountDownLatch(1);

        Callable<Boolean> withdraw = () -> {
            ready.countDown();
            start.await();

            try {
                account.debit(700L);
                return true;
            } catch (IllegalStateException insufficientBalance) {
                return false;
            }
        };

        try {
            Future<Boolean> first = executor.submit(withdraw);
            Future<Boolean> second = executor.submit(withdraw);

            assertTrue(ready.await(5, TimeUnit.SECONDS), "Workers did not become ready");
            start.countDown();

            boolean firstSucceeded = first.get(5, TimeUnit.SECONDS);
            boolean secondSucceeded = second.get(5, TimeUnit.SECONDS);

            assertNotEquals(firstSucceeded, secondSucceeded);
            assertEquals(300L, account.getBalance());
        } finally {
            executor.shutdownNow();
        }
    }

    @Test
    void creditToAnotherAccountCompletesWhileFirstAccountIsLocked() {
        Account firstAccount = new Account(1000L);
        Account secondAccount = new Account(500L);
        ExecutorService executor = Executors.newSingleThreadExecutor();

        try {
            firstAccount.withLock(() -> {
                Future<?> credit = executor.submit(() -> secondAccount.credit(200L));

                try {
                    credit.get(5, TimeUnit.SECONDS);
                } catch (TimeoutException e) {
                    throw new AssertionError(
                            "Credit to account B did not finish while account A was locked", e);
                } catch (ExecutionException e) {
                    throw new AssertionError("Credit to account B failed", e.getCause());
                } catch (InterruptedException e) {
                    Thread.currentThread().interrupt();
                    throw new AssertionError("Test was interrupted", e);
                }
            });

            assertEquals(1000L, firstAccount.getBalance());
            assertEquals(700L, secondAccount.getBalance());
        } finally {
            executor.shutdownNow();
        }
    }

}

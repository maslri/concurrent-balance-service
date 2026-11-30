package interview.balance;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class BalanceChangeTest {

    @Test
    void creditAddsToBalance() {
        assertEquals(1500L, BalanceChange.credit(1000L, 500L));
    }

    @Test
    void debitSubtractsFromBalance() {
        assertEquals(300L, BalanceChange.debit(1000L, 700L));
    }

    @Test
    void debitCanLeaveZeroBalance() {
        assertEquals(0L, BalanceChange.debit(700L, 700L));
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L})
    void creditRejectsNonPositiveAmounts(long amount) {
        assertThrows(IllegalArgumentException.class, () -> BalanceChange.credit(1000L, amount));
    }

    @ParameterizedTest
    @ValueSource(longs = {0L, -1L})
    void debitRejectsNonPositiveAmounts(long amount) {
        assertThrows(IllegalArgumentException.class, () -> BalanceChange.debit(1000L, amount));
    }

    @Test
    void debitRejectsInsufficientBalance() {
        assertThrows(IllegalStateException.class, () -> BalanceChange.debit(1000L, 1200L));
    }

    @Test
    void creditRejectsOverflow() {
        assertThrows(ArithmeticException.class, () -> BalanceChange.credit(Long.MAX_VALUE, 1L));
    }
}

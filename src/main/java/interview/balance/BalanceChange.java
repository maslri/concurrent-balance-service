package interview.balance;

import interview.balance.exception.BalanceOverflowException;
import interview.balance.exception.InsufficientFundsException;

public final class BalanceChange {

    private BalanceChange() {
    }

    public static long credit(long balance, long amount) {
        requirePositiveAmount(amount);
        // return Math.addExact(balance, amount);
        try {
            return Math.addExact(balance, amount);
        } catch (ArithmeticException exception) {
            throw new BalanceOverflowException(exception);
        }
    }

    public static long debit(long balance, long amount) {
        requirePositiveAmount(amount);
        if (amount > balance) {
            // throw new IllegalStateException("Insufficient balance");
            throw new InsufficientFundsException();
        }
        return balance - amount;
    }

    private static void requirePositiveAmount(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }
    }
}

package interview.balance;

final class BalanceChange {

    private BalanceChange() {
    }

    static long credit(long balance, long amount) {
        requirePositiveAmount(amount);
        return Math.addExact(balance, amount);
    }

    static long debit(long balance, long amount) {
        requirePositiveAmount(amount);
        if (amount > balance) {
            throw new IllegalStateException("Insufficient balance");
        }
        return balance - amount;
    }

    private static void requirePositiveAmount(long amount) {
        if (amount <= 0) {
            throw new IllegalArgumentException("Amount must be positive");
        }
    }
}

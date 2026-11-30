package interview.balance;

import java.util.concurrent.locks.ReentrantLock;

final class Account {

    private final ReentrantLock lock = new ReentrantLock();
    private long balance;

    Account(long initialBalance) {
        if (initialBalance < 0) {
            throw new IllegalArgumentException("Initial balance must not be negative");
        }
        this.balance = initialBalance;
    }

    void credit(long amount) {
        lock.lock();
        try {
            balance = BalanceChange.credit(balance, amount);
        } finally {
            lock.unlock();
        }
    }

    void debit(long amount) {
        lock.lock();
        try {
            balance = BalanceChange.debit(balance, amount);
        } finally {
            lock.unlock();
        }
    }

    long getBalance() {
        lock.lock();
        try {
            return balance;
        } finally {
            lock.unlock();
        }
    }

    void withLock(Runnable action) {
        lock.lock();
        try {
            action.run();
        } finally {
            lock.unlock();
        }
    }

    void transferTo(Account destination, long amount, boolean sourceFirst) {
        Account firstToLock = sourceFirst ? this : destination;
        Account secondToLock = sourceFirst ? destination : this;

        firstToLock.withLock(() -> {
            secondToLock.withLock(() -> {
                long newSourceBalance = BalanceChange.debit(this.balance, amount);
                long newDestinationBalance = BalanceChange.credit(destination.balance, amount);

                this.balance = newSourceBalance;
                destination.balance = newDestinationBalance;
            });
        });
    }
}

package interview.balance;

import java.util.HashMap;
import java.util.Map;
import java.util.Objects;
import java.util.concurrent.ConcurrentHashMap;

import interview.balance.exception.AccountNotFoundException;
import interview.balance.exception.SameAccountTransferException;
import interview.balance.exception.TransactionConflictException;

public final class InMemoryBalanceService implements BalanceService {

    private final Map<String, Account> accounts;
    private final ConcurrentHashMap<String, TransactionRequest> completedTransactions = new ConcurrentHashMap<>();

    private enum Operation {
        CREDIT, DEBIT, TRANSFER
    }

    private record TransactionRequest(Operation operation, String accountId, String destinationAccountId, long amount) {}

    public InMemoryBalanceService(Map<String, Long> initialBalances) {
        Objects.requireNonNull(initialBalances, "Initial balances are required");

        Map<String, Account> initialAccounts = new HashMap<>();
        for (Map.Entry<String, Long> entry : initialBalances.entrySet()) {
            String accountId = requireId(entry.getKey(), "Account ID");
            Long balance = entry.getValue();
            if (balance == null) {
                throw new IllegalArgumentException("Initial balance is required");
            }
            initialAccounts.put(accountId, new Account(balance));
        }
        this.accounts = Map.copyOf(initialAccounts);
    }

    @Override
    public void credit(String accountId, long amount, String transactionId) {
        requireId(transactionId, "Transaction ID");
        Account account = findAccount(accountId);

        TransactionRequest request = new TransactionRequest(Operation.CREDIT, accountId, null, amount);

        executeOnce(transactionId, request, () -> account.credit(amount));
    }

    @Override
    public void debit(String accountId, long amount, String transactionId) {
        requireId(transactionId, "Transaction ID");
        Account account = findAccount(accountId);

        TransactionRequest request = new TransactionRequest(Operation.DEBIT, accountId, null, amount);

        executeOnce(transactionId, request, () -> account.debit(amount));
    }

    @Override
    public void transfer(String sourceAccountId, String destinationAccountId,
            long amount, String transactionId) {
        requireId(transactionId, "Transaction ID");

        Account source = findAccount(sourceAccountId);
        Account destination = findAccount(destinationAccountId);

        TransactionRequest request = new TransactionRequest(Operation.TRANSFER, sourceAccountId, destinationAccountId, amount);

        if (source == destination) {
            // throw new IllegalArgumentException("Source and destination must differ");
            throw new SameAccountTransferException();
        }

        boolean sourceFirst = sourceAccountId.compareTo(destinationAccountId) < 0;
        executeOnce(transactionId, request, () -> source.transferTo(destination, amount, sourceFirst));
    }

    @Override
    public long getBalance(String accountId) {
        return findAccount(accountId).getBalance();
    }

    private Account findAccount(String accountId) {
        requireId(accountId, "Account ID");
        Account account = accounts.get(accountId);
        if (account == null) {
            // throw new IllegalArgumentException("Unknown account: " + accountId);
            throw new AccountNotFoundException(accountId);
        }
        return account;
    }

    private static String requireId(String id, String label) {
        if (id == null || id.isBlank()) {
            throw new IllegalArgumentException(label + " is required");
        }
        return id;
    }

    private void executeOnce(String transactionId, TransactionRequest request, Runnable action) {
        completedTransactions.compute(transactionId, (id, previous) -> {
            if (previous != null) {
                if (!previous.equals(request)) {
                    // throw new IllegalArgumentException("Transaction ID already used for a different request: " + id);
                    throw new TransactionConflictException(transactionId);
                }
                return previous;
            }

            action.run();
            return request;
        });
    }
}

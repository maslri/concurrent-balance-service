package interview.balance;

import javax.sql.DataSource;

import interview.balance.exception.AccountNotFoundException;
import interview.balance.exception.InvalidBalanceRequestException;
import interview.balance.exception.SameAccountTransferException;
import interview.balance.exception.TransactionConflictException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.support.JdbcTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;

public final class SqlServerBalanceService implements BalanceService {
    private final JdbcTemplate jdbc;
    private final TransactionTemplate transaction;

    public SqlServerBalanceService(DataSource dataSource) {
        this.jdbc = new JdbcTemplate(dataSource);
        this.transaction = new TransactionTemplate(new JdbcTransactionManager(dataSource));
        this.transaction.setPropagationBehavior(TransactionDefinition.PROPAGATION_REQUIRES_NEW);
        this.transaction.setIsolationLevel(TransactionDefinition.ISOLATION_READ_COMMITTED);
    }

    @Override
    public void credit(String accountId, long amount, String transactionId) {
        execute(transactionId, new Request(Operation.CREDIT, accountId, null, amount));
    }

    @Override
    public void debit(String accountId, long amount, String transactionId) {
        execute(transactionId, new Request(Operation.DEBIT, accountId, null, amount));
    }

    @Override
    public void transfer(String sourceAccountId, String destinationAccountId,
            long amount, String transactionId) {
        requireId(destinationAccountId, "Destination account ID");
        if (destinationAccountId.equals(sourceAccountId)) {
            throw new SameAccountTransferException();
        }
        execute(transactionId, new Request(Operation.TRANSFER, sourceAccountId,
                destinationAccountId, amount));
    }

    @Override
    public long getBalance(String accountId) {
        requireId(accountId, "Account ID");
        return readBalance("SELECT balance FROM dbo.accounts WHERE account_id = ?", accountId);
    }

    private void execute(String transactionId, Request request) {
        requireId(transactionId, "Transaction ID");
        requireId(request.accountId(), "Account ID");
        if (request.amount() <= 0) {
            throw new InvalidBalanceRequestException("Amount must be positive");
        }

        try {
            transaction.executeWithoutResult(status -> applyRequest(transactionId, request));
        } catch (DuplicateTransactionInsert duplicate) {
            // The losing write transaction has rolled back before reading the winner's record.
            Request existing = transaction.execute(status -> findRequest(transactionId));
            if (existing == null) {
                throw duplicate;
            }
            requireSameRequest(transactionId, request, existing);
        }
    }

    private void applyRequest(String transactionId, Request request) {
        String source = request.accountId();
        String destination = request.destinationAccountId();
        long sourceBalance;
        long destinationBalance = 0;
        if (destination != null && destination.compareTo(source) < 0) {
            destinationBalance = lockBalance(destination);
            sourceBalance = lockBalance(source);
        } else {
            sourceBalance = lockBalance(source);
            if (destination != null) {
                destinationBalance = lockBalance(destination);
            }
        }

        Request existing = findRequest(transactionId);
        if (existing != null) {
            requireSameRequest(transactionId, request, existing);
            return;
        }
        insertRequest(transactionId, request);

        switch (request.operation()) {
            case CREDIT -> updateBalance(source, BalanceChange.credit(sourceBalance, request.amount()));
            case DEBIT -> updateBalance(source, BalanceChange.debit(sourceBalance, request.amount()));
            case TRANSFER -> {
                long newSource = BalanceChange.debit(sourceBalance, request.amount());
                long newDestination = BalanceChange.credit(destinationBalance, request.amount());
                updateBalance(source, newSource);
                updateBalance(destination, newDestination);
            }
        }
    }

    private long lockBalance(String accountId) {
        return readBalance("""
                SELECT balance FROM dbo.accounts WITH (UPDLOCK, ROWLOCK) WHERE account_id = ?
                """, accountId);
    }

    private long readBalance(String sql, String accountId) {
        Long result = jdbc.query(sql, rs -> rs.next() ? rs.getLong(1) : null, accountId);
        if (result == null) {
            throw new AccountNotFoundException(accountId);
        }
        return result;
    }

    private Request findRequest(String transactionId) {
        return jdbc.query("""
                SELECT operation, account_id, destination_account_id, amount
                FROM dbo.transactions WHERE transaction_id = ?
                """, rs -> rs.next()
                ? new Request(Operation.valueOf(rs.getString(1)), rs.getString(2),
                        rs.getString(3), rs.getLong(4))
                : null, transactionId);
    }

    private void insertRequest(String transactionId, Request request) {
        try {
            jdbc.update("""
                    INSERT INTO dbo.transactions
                        (transaction_id, operation, account_id, destination_account_id, amount)
                    VALUES (?, ?, ?, ?, ?)
                    """, transactionId, request.operation().name(), request.accountId(),
                    request.destinationAccountId(), request.amount());
        } catch (DuplicateKeyException duplicate) {
            throw new DuplicateTransactionInsert(duplicate);
        }
    }

    private void updateBalance(String accountId, long balance) {
        if (jdbc.update("UPDATE dbo.accounts SET balance = ? WHERE account_id = ?",
                balance, accountId) != 1) {
            throw new AccountNotFoundException(accountId);
        }
    }

    private static void requireSameRequest(String transactionId, Request request, Request existing) {
        if (!existing.equals(request)) {
            throw new TransactionConflictException(transactionId);
        }
    }

    private static void requireId(String id, String label) {
        if (id == null || id.isBlank() || id.length() > 128 || id.endsWith(" ")) {
            throw new InvalidBalanceRequestException(
                    label + " must contain 1 to 128 characters and cannot end in a space");
        }
    }

    private enum Operation { CREDIT, DEBIT, TRANSFER }

    private record Request(Operation operation, String accountId, String destinationAccountId,
                           long amount) {
    }

    private static final class DuplicateTransactionInsert extends RuntimeException {
        DuplicateTransactionInsert(DuplicateKeyException cause) {
            super(cause);
        }
    }
}

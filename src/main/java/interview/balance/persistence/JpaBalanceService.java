package interview.balance.persistence;

import interview.balance.BalanceService;
import interview.balance.exception.InvalidBalanceRequestException;
import interview.balance.exception.SameAccountTransferException;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Service;

import static interview.balance.persistence.BalanceRequest.Operation.CREDIT;
import static interview.balance.persistence.BalanceRequest.Operation.DEBIT;
import static interview.balance.persistence.BalanceRequest.Operation.TRANSFER;

@Service
@Profile("db")
public class JpaBalanceService implements BalanceService {
    private final JpaBalanceStore store;

    JpaBalanceService(JpaBalanceStore store) {
        this.store = store;
    }

    @Override
    public void credit(String accountId, long amount, String transactionId) {
        execute(transactionId, new BalanceRequest(CREDIT, accountId, null, amount));
    }

    @Override
    public void debit(String accountId, long amount, String transactionId) {
        execute(transactionId, new BalanceRequest(DEBIT, accountId, null, amount));
    }

    @Override
    public void transfer(String sourceAccountId, String destinationAccountId, long amount, String transactionId) {
        requireId(destinationAccountId, "Destination account ID");
        if (destinationAccountId.equals(sourceAccountId)) {
            throw new SameAccountTransferException();
        }
        execute(transactionId, new BalanceRequest(TRANSFER, sourceAccountId, destinationAccountId, amount));
    }

    @Override
    public long getBalance(String accountId) {
        requireId(accountId, "Account ID");
        return store.getBalance(accountId);
    }

    private void execute(String transactionId, BalanceRequest request) {
        requireId(transactionId, "Transaction ID");
        requireId(request.accountId(), "Account ID");
        if (request.amount() <= 0) {
            throw new InvalidBalanceRequestException("Amount must be positive");
        }

        try {
            store.apply(transactionId, request);
        } catch (JpaBalanceStore.DuplicateIdentifier duplicate) {
            // The write transaction has rolled back before the proxy returns the exception.
            BalanceRequest committed = store.findCommittedRequest(transactionId);
            if (committed == null) {
                throw duplicate;
            }
            JpaBalanceStore.requireSameRequest(transactionId, request, committed);
        }
    }

    private static void requireId(String id, String label) {
        if (id == null || id.isBlank() || id.length() > 128 || id.endsWith(" ")) {
            throw new InvalidBalanceRequestException(
                    label + " must contain 1 to 128 characters and cannot end in a space");
        }
    }
}

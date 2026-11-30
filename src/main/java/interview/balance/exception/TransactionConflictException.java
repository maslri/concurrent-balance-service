package interview.balance.exception;

public class TransactionConflictException extends IllegalArgumentException {

    public TransactionConflictException(String transactionId) {
        super("Transaction ID already used for a different request: " + transactionId);
    }
}

package interview.balance.exception;

public class InsufficientFundsException extends IllegalStateException {

    public InsufficientFundsException() {
        super("Insufficient balance");
    }
}

package interview.balance.exception;

public class BalanceOverflowException extends ArithmeticException {

    public BalanceOverflowException(ArithmeticException cause) {
        super("The resulting balance exceeds the supported range.");
        initCause(cause);
    }
}

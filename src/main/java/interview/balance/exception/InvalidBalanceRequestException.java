package interview.balance.exception;

public class InvalidBalanceRequestException extends IllegalArgumentException {
    public InvalidBalanceRequestException(String message) {
        super(message);
    }
}

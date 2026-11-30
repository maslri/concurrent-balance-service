package interview.balance.exception;

public class SameAccountTransferException extends IllegalArgumentException {

    public SameAccountTransferException() {
        super("Source and destination must differ");
    }
}

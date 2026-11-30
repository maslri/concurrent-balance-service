package interview.balance.exception;

public class AccountNotFoundException extends IllegalArgumentException {

    public AccountNotFoundException(String accountId) {
        super("Unknown account: " + accountId);
    }
}

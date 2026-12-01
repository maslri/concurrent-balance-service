package interview.balance.mcp;

import java.util.regex.Pattern;

import interview.balance.BalanceService;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("mcp")
public class BalanceTools {

    private static final Pattern WHOLE_AMOUNT = Pattern.compile("[0-9]{1,19}");
    private static final String AMOUNT_DESCRIPTION
            = "Positive whole amount as a decimal string, for example \"200\".";
    private static final String TRANSACTION_ID_DESCRIPTION
            = "Unique transaction ID. Reuse it with the same arguments when retrying.";

    public record BalanceResult(String accountId, String balance) {}

    public record TransactionResult(String transactionId, String status) {}

    private final BalanceService balanceService;

    public BalanceTools(BalanceService balanceService) {
        this.balanceService = balanceService;
    }

    @McpTool(
            name = "get_balance",
            description = """
                    Read the current balance of an account.
                    The exact integer balance is returned as a decimal string.
                    """,
            generateOutputSchema = true,
            annotations = @McpTool.McpAnnotations(readOnlyHint = true, destructiveHint = false)
    )
    public BalanceResult getBalance(
            @McpToolParam(description = "Account ID, for example A or B", required = true) String accountId) {
        requireId(accountId, "accountId");
        return new BalanceResult(accountId, Long.toString(balanceService.getBalance(accountId)));
    }

    @McpTool(name = "credit", description = "Add funds to a local demo account.",
            generateOutputSchema = true,
            annotations = @McpTool.McpAnnotations(
                    readOnlyHint = false, destructiveHint = true, idempotentHint = true))
    public TransactionResult credit(
            @McpToolParam(description = "Account to credit", required = true) String accountId,
            @McpToolParam(description = AMOUNT_DESCRIPTION, required = true) String amount,
            @McpToolParam(description = TRANSACTION_ID_DESCRIPTION, required = true) String transactionId) {
        requireId(accountId, "accountId");
        requireId(transactionId, "transactionId");
        balanceService.credit(accountId, parseAmount(amount), transactionId);
        return new TransactionResult(transactionId, "ok");
    }

    @McpTool(name = "debit", description = "Withdraw funds from a local demo account.",
            generateOutputSchema = true,
            annotations = @McpTool.McpAnnotations(
                    readOnlyHint = false, destructiveHint = true, idempotentHint = true))
    public TransactionResult debit(
            @McpToolParam(description = "Account to debit", required = true) String accountId,
            @McpToolParam(description = AMOUNT_DESCRIPTION, required = true) String amount,
            @McpToolParam(description = TRANSACTION_ID_DESCRIPTION, required = true) String transactionId) {
        requireId(accountId, "accountId");
        requireId(transactionId, "transactionId");
        balanceService.debit(accountId, parseAmount(amount), transactionId);
        return new TransactionResult(transactionId, "ok");
    }

    @McpTool(name = "transfer", description = "Move funds between two local demo accounts.",
            generateOutputSchema = true,
            annotations = @McpTool.McpAnnotations(
                    readOnlyHint = false, destructiveHint = true, idempotentHint = true))
    public TransactionResult transfer(
            @McpToolParam(description = "Account to debit", required = true) String sourceAccountId,
            @McpToolParam(description = "Account to credit", required = true) String destinationAccountId,
            @McpToolParam(description = AMOUNT_DESCRIPTION, required = true) String amount,
            @McpToolParam(description = TRANSACTION_ID_DESCRIPTION, required = true) String transactionId) {
        requireId(sourceAccountId, "sourceAccountId");
        requireId(destinationAccountId, "destinationAccountId");
        requireId(transactionId, "transactionId");
        balanceService.transfer(sourceAccountId, destinationAccountId, parseAmount(amount), transactionId);
        return new TransactionResult(transactionId, "ok");
    }

    private static void requireId(String value, String name) {
        if (value == null || value.isBlank()) {
            throw new IllegalArgumentException(name + " is required");
        }
    }

    private static long parseAmount(String amount) {
        if (amount != null && WHOLE_AMOUNT.matcher(amount).matches()) {
            try {
                long value = Long.parseLong(amount);
                if (value > 0) {
                    return value;
                }
            } catch (NumberFormatException exception) {
                throw new IllegalArgumentException("Amount is outside the supported range", exception);
            }
        }
        throw new IllegalArgumentException("Amount must be a positive whole number");
    }

}

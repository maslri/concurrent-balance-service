package interview.balance.mcp;

import interview.balance.BalanceService;
import org.springframework.ai.mcp.annotation.McpTool;
import org.springframework.ai.mcp.annotation.McpToolParam;
import org.springframework.context.annotation.Profile;
import org.springframework.stereotype.Component;

@Component
@Profile("mcp")
public class BalanceTools {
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
            @McpToolParam(description = "Account ID, for example A or B", required = true)
            String accountId) {
        if (accountId == null || accountId.isBlank()) {
            throw new IllegalArgumentException("Account ID is required");
        }
        return new BalanceResult(accountId, Long.toString(balanceService.getBalance(accountId)));
    }

    public record BalanceResult(String accountId, String balance) {
    }
}

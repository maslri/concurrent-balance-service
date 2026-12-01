package interview.balance;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.contains;
import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.is;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.asyncDispatch;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("mcp")
class BalanceMcpTest {
    private static final String PROTOCOL = "2025-03-26";

    @Autowired private MockMvc mockMvc;

    @Test
    void initializesOverHttp() throws Exception {
        request("""
                {"jsonrpc":"2.0","id":1,"method":"initialize","params":{
                    "protocolVersion":"2025-03-26","capabilities":{},
                    "clientInfo":{"name":"balance-test","version":"1.0"}
                }}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.serverInfo.name").value("concurrent-balance-service"))
                .andExpect(jsonPath("$.result.capabilities.tools").exists());
    }

    @Test
    void listsAllFourToolsAndDistinguishesReadsFromWrites() throws Exception {
        request("""
                {"jsonrpc":"2.0","id":2,"method":"tools/list"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.tools[*].name",
                        containsInAnyOrder("get_balance", "credit", "debit", "transfer")))
                .andExpect(jsonPath("$.result.tools[?(@.annotations.readOnlyHint == true)].name",
                        contains("get_balance")))
                .andExpect(jsonPath("$.result.tools[?(@.annotations.destructiveHint == true)].name",
                        containsInAnyOrder("credit", "debit", "transfer")))
                .andExpect(jsonPath("$.result.tools[?(@.annotations.idempotentHint == true && @.annotations.readOnlyHint == false)].name",
                        containsInAnyOrder("credit", "debit", "transfer")));
    }

    @Test
    void returnsTheBalanceOnRepeatedReads() throws Exception {
        callGetBalance("A")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.accountId").value("A"))
                .andExpect(jsonPath("$.result.structuredContent.balance").value("1000"));
        callGetBalance("A")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.balance").value("1000"));
    }

    @Test
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
    void restSeesMcpWritesAndMcpPreservesTheExactLongBalance() throws Exception {
        expectSuccessfulTransaction(callTool("credit",
                accountTransaction("B", "9223372036854775307", "fill-mcp-demo")), "fill-mcp-demo");

        callGetBalance("B")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.balance").value("9223372036854775807"));

        mockMvc.perform(get("/api/v1/accounts/B/balance"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.balance").value(is(Long.MAX_VALUE), Long.class));
    }

    @Test
    void reportsAnUnknownAccountAsAToolError() throws Exception {
        callGetBalance("Z")
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.isError").value(true));
    }

    @Test
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
    void creditAppliesOnlyOnceAcrossMcpAndRestRetries() throws Exception {
        String arguments = accountTransaction("A", "200", "mcp-credit");
        expectSuccessfulTransaction(callTool("credit", arguments), "mcp-credit");
        expectSuccessfulTransaction(callTool("credit", arguments), "mcp-credit");

        mockMvc.perform(post("/api/v1/accounts/A/credits")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":200,"transactionId":"mcp-credit"}
                                """))
                .andExpect(status().isNoContent());
        expectBalance("A", "1200");
    }

    @Test
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
    void debitRetrySucceedsEvenWhenTheRemainingBalanceIsTooLow() throws Exception {
        String arguments = accountTransaction("A", "700", "mcp-debit");
        expectSuccessfulTransaction(callTool("debit", arguments), "mcp-debit");
        expectSuccessfulTransaction(callTool("debit", arguments), "mcp-debit");
        expectBalance("A", "300");
    }

    @Test
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
    void transferRetryDoesNotMoveFundsAgain() throws Exception {
        String arguments = """
                {"sourceAccountId":"A","destinationAccountId":"B","amount":"200","transactionId":"mcp-transfer"}
                """;
        expectSuccessfulTransaction(callTool("transfer", arguments), "mcp-transfer");
        expectSuccessfulTransaction(callTool("transfer", arguments), "mcp-transfer");
        expectBalance("A", "800");
        expectBalance("B", "700");
    }

    @Test
    @DirtiesContext(methodMode = DirtiesContext.MethodMode.AFTER_METHOD)
    void rejectsChangingTheAmountOrOperationOfASuccessfulTransaction() throws Exception {
        String id = "mcp-conflict";
        expectSuccessfulTransaction(callTool("credit", accountTransaction("A", "200", id)), id);
        expectToolError(callTool("credit", accountTransaction("A", "300", id)));
        expectToolError(callTool("debit", accountTransaction("A", "200", id)));
        expectBalance("A", "1200");
    }

    @Test
    void rejectsTransferWithoutEnoughFundsAndLeavesBothBalancesUnchanged() throws Exception {
        expectToolError(callTool("transfer", """
                {"sourceAccountId":"A","destinationAccountId":"B","amount":"1200","transactionId":"mcp-insufficient"}
                """));
        expectBalance("A", "1000");
        expectBalance("B", "500");
    }

    @ParameterizedTest
    @ValueSource(strings = {"0", "-1", "1.5", "1e2", "9223372036854775808"})
    void rejectsInvalidAmountsInsteadOfRoundingOrOverflowing(String amount) throws Exception {
        expectToolError(callTool("credit", accountTransaction("A", amount, "mcp-invalid-amount")));
        expectBalance("A", "1000");
    }

    private static void expectSuccessfulTransaction(ResultActions actions, String id) throws Exception {
        actions.andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.transactionId").value(id))
                .andExpect(jsonPath("$.result.structuredContent.status").value("ok"));
    }

    private static void expectToolError(ResultActions actions) throws Exception {
        actions.andExpect(status().isOk()).andExpect(jsonPath("$.result.isError").value(true));
    }

    private void expectBalance(String accountId, String expected) throws Exception {
        callGetBalance(accountId)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.structuredContent.balance").value(expected));
    }

    private static String accountTransaction(String accountId, String amount, String transactionId) {
        return """
                {"accountId":"%s","amount":"%s","transactionId":"%s"}
                """.formatted(accountId, amount, transactionId);
    }

    private ResultActions callGetBalance(String accountId) throws Exception {
        return callTool("get_balance", """
                {"accountId":"%s"}
                """.formatted(accountId));
    }

    private ResultActions callTool(String name, String arguments) throws Exception {
        return request("""
                {"jsonrpc":"2.0","id":3,"method":"tools/call","params":{
                    "name":"%s","arguments":%s
                }}
                """.formatted(name, arguments));
    }

    private ResultActions request(String body) throws Exception {
        var actions = mockMvc.perform(post("/mcp")
                .contentType(MediaType.APPLICATION_JSON)
                .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                .header("MCP-Protocol-Version", PROTOCOL)
                .content(body));
        var result = actions.andReturn();
        return result.getRequest().isAsyncStarted()
                ? mockMvc.perform(asyncDispatch(result))
                : actions;
    }
}

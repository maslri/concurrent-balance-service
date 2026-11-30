package interview.balance;

import static org.hamcrest.Matchers.containsInAnyOrder;
import static org.hamcrest.Matchers.is;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.content;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@AutoConfigureMockMvc
@DirtiesContext(classMode = DirtiesContext.ClassMode.AFTER_EACH_TEST_METHOD)
class BalanceControllerTest {

    private static final String ACCOUNTS = "/api/v1/accounts";
    private static final String TRANSFERS = "/api/v1/transfers";

    @Autowired
    private MockMvc mockMvc;

    @Test
    void mcpEndpointIsUnavailableInTheDefaultProfile() throws Exception {
        mockMvc.perform(post("/mcp").contentType(MediaType.APPLICATION_JSON)
                        .accept(MediaType.APPLICATION_JSON, MediaType.TEXT_EVENT_STREAM)
                        .content("""
                                {"jsonrpc":"2.0","id":1,"method":"tools/list"}
                                """))
                .andExpect(status().isNotFound());
    }

    @Test
    void returnsBalanceForKnownAccount() throws Exception {
        expectBalance("A", 1000L);
    }

    @Test
    void returnsNotFoundForUnknownAccount() throws Exception {
        expectProblem(mockMvc.perform(get(ACCOUNTS + "/{accountId}/balance", "Z")),
                404, "ACCOUNT_NOT_FOUND");
    }

    @Test
    void creditsOnlyOnceWhenTheSameRequestIsRetried() throws Exception {
        String path = ACCOUNTS + "/A/credits";
        String body = amountRequest(200, "credit-1");

        expectNoContent(postJson(path, body));
        expectBalance("A", 1200L);
        expectNoContent(postJson(path, body));
        expectBalance("A", 1200L);
    }

    @Test
    void debitsOnlyOnceWhenRetriedAfterBalanceDropsBelowAmount() throws Exception {
        String path = ACCOUNTS + "/A/debits";
        String body = amountRequest(700, "debit-1");

        expectNoContent(postJson(path, body));
        expectBalance("A", 300L);
        expectNoContent(postJson(path, body));
        expectBalance("A", 300L);
    }

    @Test
    void transfersOnlyOnceWhenTheSameRequestIsRetried() throws Exception {
        String body = transferRequest("A", "B", 200, "transfer-1");

        expectNoContent(postJson(TRANSFERS, body));
        expectBalances(800L, 700L);
        expectNoContent(postJson(TRANSFERS, body));
        expectBalances(800L, 700L);
    }

    @Test
    void transactionConflictKeepsTheOriginalRequestAndBalance() throws Exception {
        String credits = ACCOUNTS + "/A/credits";
        String original = amountRequest(200, "shared-id");

        expectNoContent(postJson(credits, original));
        expectProblem(postJson(credits, amountRequest(300, "shared-id")),
                409, "TRANSACTION_ID_CONFLICT");
        expectProblem(postJson(ACCOUNTS + "/A/debits", original),
                409, "TRANSACTION_ID_CONFLICT");
        expectBalance("A", 1200L);

        expectNoContent(postJson(credits, original));
        expectBalance("A", 1200L);
    }

    @ParameterizedTest
    @CsvSource({"Z, B", "A, Z"})
    void rejectsTransferWhenEitherAccountIsUnknown(String source, String destination)
            throws Exception {
        expectProblem(postJson(TRANSFERS, transferRequest(source, destination, 200, "unknown")),
                404, "ACCOUNT_NOT_FOUND");
        expectBalances(1000L, 500L);
    }

    @Test
    void insufficientFundsLeaveDebitIdAvailableForRetry() throws Exception {
        String debits = ACCOUNTS + "/A/debits";
        String body = amountRequest(1200, "debit-retry");

        expectProblem(postJson(debits, body), 422, "INSUFFICIENT_FUNDS");
        expectBalance("A", 1000L);

        expectNoContent(postJson(ACCOUNTS + "/A/credits", amountRequest(500, "fund-account")));
        expectNoContent(postJson(debits, body));
        expectBalance("A", 300L);
    }

    @Test
    void insufficientFundsLeaveBothTransferBalancesUnchanged() throws Exception {
        expectProblem(postJson(TRANSFERS, transferRequest("A", "B", 1200, "too-large")),
                422, "INSUFFICIENT_FUNDS");
        expectBalances(1000L, 500L);
    }

    @Test
    void destinationOverflowLeavesBothTransferBalancesUnchanged() throws Exception {
        expectNoContent(postJson(ACCOUNTS + "/B/credits",
                amountRequest(Long.MAX_VALUE - 500L, "fill-destination")));

        expectProblem(postJson(TRANSFERS, transferRequest("A", "B", 200, "overflow")),
                422, "BALANCE_OVERFLOW");
        expectBalances(1000L, Long.MAX_VALUE);
    }

    @Test
    void rejectsTransfersToTheSameAccount() throws Exception {
        expectProblem(postJson(TRANSFERS, transferRequest("A", "A", 200, "same-account")),
                400, "SAME_ACCOUNT_TRANSFER");
        expectBalances(1000L, 500L);
    }

    @ParameterizedTest
    @ValueSource(longs = {0, -1})
    void identifiesTheInvalidTransferAmount(long amount) throws Exception {
        expectProblem(postJson(TRANSFERS, transferRequest("A", "B", amount, "invalid-amount")),
                400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[*].field", containsInAnyOrder("amount")));
        expectBalances(1000L, 500L);
    }

    @Test
    void reportsMissingAmountAndBlankTransactionId() throws Exception {
        expectProblem(postJson(ACCOUNTS + "/A/credits", """
                {"transactionId":" "}
                """), 400, "VALIDATION_FAILED")
                .andExpect(jsonPath("$.errors[*].field",
                        containsInAnyOrder("amount", "transactionId")));
        expectBalance("A", 1000L);
    }

    @ParameterizedTest
    @ValueSource(strings = {
        "{\"amount\":200,\"transactionId\":\"missing-brace\"",
        "{\"amount\":\"abc\",\"transactionId\":\"wrong-type\"}",
        "{\"amount\":9223372036854775808,\"transactionId\":\"outside-long-range\"}"
    })
    void rejectsUnreadableRequestBodies(String body) throws Exception {
        expectProblem(postJson(ACCOUNTS + "/A/credits", body), 400, "INVALID_JSON");
        expectBalance("A", 1000L);
    }

    private ResultActions postJson(String path, String body) throws Exception {
        return mockMvc.perform(post(path).contentType(MediaType.APPLICATION_JSON).content(body));
    }

    private static void expectNoContent(ResultActions response) throws Exception {
        response.andExpect(status().isNoContent()).andExpect(content().string(""));
    }

    private static ResultActions expectProblem(ResultActions response, int httpStatus, String code)
            throws Exception {
        return response.andExpect(status().is(httpStatus))
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_PROBLEM_JSON))
                .andExpect(jsonPath("$.status").value(httpStatus))
                .andExpect(jsonPath("$.code").value(code));
    }

    private void expectBalance(String accountId, long balance) throws Exception {
        mockMvc.perform(get(ACCOUNTS + "/{accountId}/balance", accountId))
                .andExpect(status().isOk())
                .andExpect(content().contentTypeCompatibleWith(MediaType.APPLICATION_JSON))
                .andExpect(jsonPath("$.accountId").value(accountId))
                .andExpect(jsonPath("$.balance").value(is(balance), Long.class));
    }

    private void expectBalances(long balanceA, long balanceB) throws Exception {
        expectBalance("A", balanceA);
        expectBalance("B", balanceB);
    }

    private static String amountRequest(long amount, String transactionId) {
        return """
                {"amount":%d,"transactionId":"%s"}
                """.formatted(amount, transactionId);
    }

    private static String transferRequest(String source, String destination, long amount,
            String transactionId) {
        return """
                {"sourceAccountId":"%s","destinationAccountId":"%s","amount":%d,"transactionId":"%s"}
                """.formatted(source, destination, amount, transactionId);
    }

}

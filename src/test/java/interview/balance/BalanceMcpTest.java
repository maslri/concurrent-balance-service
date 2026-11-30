package interview.balance;

import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.http.MediaType;
import org.springframework.test.annotation.DirtiesContext;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.ResultActions;

import static org.hamcrest.Matchers.contains;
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
    void listsOnlyTheReadOnlyBalanceTool() throws Exception {
        request("""
                {"jsonrpc":"2.0","id":2,"method":"tools/list"}
                """)
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.result.tools[*].name", contains("get_balance")))
                .andExpect(jsonPath("$.result.tools[0].annotations.readOnlyHint").value(true))
                .andExpect(jsonPath("$.result.tools[0].inputSchema.required", contains("accountId")));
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
    void mcpSeesRestUpdatesAndPreservesTheExactLongBalance() throws Exception {
        mockMvc.perform(post("/api/v1/accounts/B/credits")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("""
                                {"amount":9223372036854775307,"transactionId":"fill-mcp-demo"}
                                """))
                .andExpect(status().isNoContent());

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

    private ResultActions callGetBalance(String accountId) throws Exception {
        return request("""
                {"jsonrpc":"2.0","id":3,"method":"tools/call","params":{
                    "name":"get_balance","arguments":{"accountId":"%s"}
                }}
                """.formatted(accountId));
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

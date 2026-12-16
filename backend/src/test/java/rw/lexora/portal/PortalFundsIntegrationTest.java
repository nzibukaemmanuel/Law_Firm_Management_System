package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** A client sees the money the firm holds for them, in the system's own words, and nobody else's. */
class PortalFundsIntegrationTest extends ApiTestBase {
    private String name() { return "Fu" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String portalLogin(String staff, String clientId) throws Exception {
        MvcResult r = postJson(staff, "/api/v1/clients/" + clientId + "/portal-users",
                "{'email':'c-%s@client.rw','fullName':'Portal Person'}".formatted(UUID.randomUUID()));
        UUID uid = UUID.fromString(read(r, "$.data.userId"));
        jdbc.update("update users set status = 'ACTIVE', password_hash = ? where id = ?", encoder.encode(PW), uid);
        User u = users.findById(uid).orElseThrow();
        return token(u);
    }

    private void deposit(String acc, String client, long amount, String note) throws Exception {
        MvcResult r = postJson(acc, "/api/v1/trust/deposits", "{'clientId':'%s','amount':%d,'method':'BANK_TRANSFER','reference':'REF-%d','entryDate':'%s','description':'%s','idempotencyKey':'%s'}"
                .formatted(client, amount, amount, LocalDate.now(), note, UUID.randomUUID()));
        assertThat(r.getResponse().getStatus()).isEqualTo(201);
    }

    @Test
    void clientSeesBalanceAndLinesWithRunningTotalButNotStaffNotes() throws Exception {
        String lawyer = token(user("LAWYER"));
        String acc = token(user("ACCOUNTANT"));
        String c = createClient(lawyer, name(), "Funds");
        String other = createClient(lawyer, name(), "Other");
        String portal = portalLogin(lawyer, c);
        deposit(acc, c, 100000, "Advance, client is difficult about fees");
        deposit(acc, c, 50000, "Second advance");
        deposit(acc, other, 777000, "Not yours");

        MvcResult r = mvc.perform(as(get("/api/v1/portal/funds"), portal)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.balance").value(150000))
                .andExpect(jsonPath("$.data.entries.length()").value(2))
                .andExpect(jsonPath("$.data.entries[0].amount").value(50000))
                .andExpect(jsonPath("$.data.entries[0].balanceAfter").value(150000))
                .andExpect(jsonPath("$.data.entries[1].balanceAfter").value(100000))
                .andExpect(jsonPath("$.data.entries[0].label").value("Money received from you")).andReturn();
        assertThat(r.getResponse().getContentAsString()).doesNotContain("difficult").doesNotContain("777000");
    }

    @Test
    void aClientWithNoMoneyHeldSeesZeroAndStaffAreRefused() throws Exception {
        String lawyer = token(user("LAWYER"));
        String portal = portalLogin(lawyer, createClient(lawyer, name(), "Empty"));
        mvc.perform(as(get("/api/v1/portal/funds"), portal)).andExpect(jsonPath("$.data.balance").value(0))
                .andExpect(jsonPath("$.data.entries.length()").value(0));
        mvc.perform(as(get("/api/v1/portal/funds"), lawyer)).andExpect(status().isForbidden());
    }
}

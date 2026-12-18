package rw.lexora.matters;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** Closing a matter shows what is still open and asks for a confirmation when something is. */
class MatterClosingCheckIntegrationTest extends ApiTestBase {

    private String name() { return "Cl" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private String check(String token, String matter) throws Exception {
        return mvc.perform(as(get("/api/v1/matters/" + matter + "/closing-check"), token)).andExpect(status().isOk())
                .andReturn().getResponse().getContentAsString();
    }

    private org.springframework.test.web.servlet.ResultActions close(String token, String matter, String extra) throws Exception {
        return mvc.perform(as(post("/api/v1/matters/" + matter + "/status"), token).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'status':'CLOSED','reason':'Work finished'" + extra + "}")));
    }

    @Test
    void aMatterWithNothingOpenIsReadyAndClosesWithoutConfirming() throws Exception {
        String t = token(user("LAWYER"));
        String m = createMatter(t, createClient(t, name(), "Clean"), "Nothing open");
        String body = check(t, m);
        org.assertj.core.api.Assertions.assertThat(com.jayway.jsonpath.JsonPath.<Boolean>read(body, "$.data.ready")).isTrue();
        org.assertj.core.api.Assertions.assertThat(com.jayway.jsonpath.JsonPath.<java.util.List<?>>read(body, "$.data.items")).isEmpty();
        close(t, m, "").andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CLOSED"));
    }

    @Test
    void openTasksAndAheadEventsBlockClosingUntilConfirmed() throws Exception {
        User lead = user("LAWYER");
        String t = token(lead);
        String m = createMatter(t, createClient(t, name(), "Tasks"), "Open tasks");
        mvc.perform(as(post("/api/v1/tasks"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'File the reply','matterId':'%s','assigneeId':'%s'}".formatted(m, lead.getId())))).andExpect(status().isCreated());
        jdbc.update("insert into calendar_events (event_type, title, matter_id, starts_at, created_by) values ('HEARING','Hearing',?::uuid, now() + interval '5 days', ?)", m, lead.getId());
        String body = check(t, m);
        org.assertj.core.api.Assertions.assertThat(com.jayway.jsonpath.JsonPath.<Boolean>read(body, "$.data.ready")).isFalse();
        org.assertj.core.api.Assertions.assertThat(com.jayway.jsonpath.JsonPath.<java.util.List<String>>read(body, "$.data.items[*].code"))
                .containsExactly("OPEN_TASKS", "UPCOMING_EVENTS");
        close(t, m, "").andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("OPEN_ITEMS"));
        close(t, m, ",'acknowledgeOpenItems':false").andExpect(status().isConflict());
        close(t, m, ",'acknowledgeOpenItems':true").andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("CLOSED"));
    }

    @Test
    void unbilledWorkUnpaidInvoicesAndTrustMoneyAreListedWithAmounts() throws Exception {
        User lead = user("LAWYER");
        String t = token(lead);
        String client = createClient(t, name(), "Money");
        String m = createMatter(t, client, "Money open");
        jdbc.update("insert into time_entries (matter_id, user_id, work_date, hours, hourly_rate, billable, description) values (?::uuid, ?, current_date, 2, 10000, true, 'Drafting')", m, lead.getId());
        jdbc.update("insert into expenses (matter_id, incurred_on, amount, description, billable, created_by) values (?::uuid, current_date, 7000, 'Court fee', true, ?)", m, lead.getId());
        jdbc.update("insert into trust_entries (client_id, matter_id, kind, signed_amount, method, description, entry_date, recorded_by) values (?::uuid, ?::uuid, 'DEPOSIT', 50000, 'CASH', 'Advance', current_date, ?)", client, m, lead.getId());
        // keep the account balance equal to its ledger, as the real service does, so the trust reconciliation tests stay true
        jdbc.update("insert into trust_accounts (client_id, balance) values (?::uuid, 50000) on conflict (client_id) do update set balance = trust_accounts.balance + 50000", client);
        String body = check(t, m);
        org.assertj.core.api.Assertions.assertThat(com.jayway.jsonpath.JsonPath.<java.util.List<String>>read(body, "$.data.items[*].code"))
                .containsExactly("UNBILLED_TIME", "UNBILLED_EXPENSES", "TRUST_HELD");
        org.assertj.core.api.Assertions.assertThat(((Number) com.jayway.jsonpath.JsonPath.read(body, "$.data.items[0].amount")).longValue()).isEqualTo(20000L);
        org.assertj.core.api.Assertions.assertThat(((Number) com.jayway.jsonpath.JsonPath.read(body, "$.data.items[1].amount")).longValue()).isEqualTo(7000L);
        org.assertj.core.api.Assertions.assertThat(((Number) com.jayway.jsonpath.JsonPath.read(body, "$.data.items[2].amount")).longValue()).isEqualTo(50000L);
    }

    @Test
    void aLawyerWithoutAccessToTheMatterCannotSeeItsClosingCheck() throws Exception {
        String owner = token(user("LAWYER"));
        String other = token(user("LAWYER"));
        String m = createMatter(owner, createClient(owner, name(), "Hidden"), "Private");
        mvc.perform(as(get("/api/v1/matters/" + m + "/closing-check"), other)).andExpect(status().isNotFound());
        mvc.perform(get("/api/v1/matters/" + m + "/closing-check")).andExpect(status().isUnauthorized());
    }
}

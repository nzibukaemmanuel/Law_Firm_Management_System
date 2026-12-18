package rw.lexora.matters;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** A matter fee budget: used = invoiced + billable work not yet invoiced; the lead is told once at 80% and at 100%. */
class MatterBudgetIntegrationTest extends ApiTestBase {
    @Autowired MatterBudgetService budgets;

    private String name() { return "Bu" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult setBudget(String token, String matter, String amount) throws Exception {
        return mvc.perform(as(MockMvcRequestBuilders.put("/api/v1/matters/" + matter + "/budget"), token)
                .contentType(MediaType.APPLICATION_JSON).content(json("{'amount':" + amount + "}"))).andReturn();
    }

    private String budgetOf(String token, String matter) throws Exception {
        return mvc.perform(as(get("/api/v1/matters/" + matter + "/budget"), token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    private void time(User u, String matter, int hours, int rate) {
        jdbc.update("insert into time_entries (matter_id, user_id, work_date, hours, hourly_rate, billable, description) values (?::uuid, ?, current_date, ?, ?, true, 'Work')", matter, u.getId(), hours, rate);
    }

    private int notices(User u, String matter) {
        return jdbc.queryForObject("select count(*) from notifications where user_id = ? and kind = 'MATTER_BUDGET' and link = ?", Integer.class, u.getId(), "/matters/" + matter);
    }

    @Test
    void withoutABudgetThereIsNoLevelAndWithOneTheUsedShareIsShown() throws Exception {
        User lead = user("LAWYER");
        String t = token(lead);
        String m = createMatter(t, createClient(t, name(), "Bud"), "Budget matter");
        Assertions.assertEquals("NONE", com.jayway.jsonpath.JsonPath.read(budgetOf(t, m), "$.data.level"));
        time(lead, m, 2, 10000);
        MvcResult r = setBudget(t, m, "100000");
        Assertions.assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        String s = budgetOf(t, m);
        Assertions.assertEquals(20, (int) com.jayway.jsonpath.JsonPath.read(s, "$.data.percent"));
        Assertions.assertEquals(20000, (int) com.jayway.jsonpath.JsonPath.read(s, "$.data.unbilled"));
        Assertions.assertEquals("OK", com.jayway.jsonpath.JsonPath.read(s, "$.data.level"));
    }

    @Test
    void theLeadIsToldOnceAt80AndOnceAt100() throws Exception {
        User lead = user("LAWYER");
        String t = token(lead);
        String m = createMatter(t, createClient(t, name(), "Bud"), "Alert matter");
        setBudget(t, m, "100000");
        time(lead, m, 8, 10000);
        budgets.runOnce();
        Assertions.assertEquals(1, notices(lead, m));
        budgets.runOnce();
        Assertions.assertEquals(1, notices(lead, m), "once per level");
        Assertions.assertEquals("WATCH", com.jayway.jsonpath.JsonPath.read(budgetOf(t, m), "$.data.level"));
        time(lead, m, 3, 10000);
        budgets.runOnce();
        Assertions.assertEquals(2, notices(lead, m));
        Assertions.assertEquals("OVER", com.jayway.jsonpath.JsonPath.read(budgetOf(t, m), "$.data.level"));
        budgets.runOnce();
        Assertions.assertEquals(2, notices(lead, m));
    }

    @Test
    void raisingTheBudgetLetsTheNoticesFireAgainAndInvoicedWorkCounts() throws Exception {
        User lead = user("LAWYER");
        String t = token(lead);
        String acc = token(user("ACCOUNTANT"));
        String m = createMatter(t, createClient(t, name(), "Bud"), "Raise matter");
        setBudget(t, m, "50000");
        String inv = read(mvc.perform(as(post("/api/v1/billing/invoices"), acc).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'matterId':'%s','items':[{'description':'Fee','quantity':1,'unitAmount':50000}]}".formatted(m)))).andReturn(), "$.data.summary.id");
        mvc.perform(as(post("/api/v1/billing/invoices/" + inv + "/issue"), acc)).andExpect(status().isOk());
        budgets.runOnce();
        Assertions.assertEquals(2, notices(lead, m), "80% and 100% reached together");
        setBudget(t, m, "500000");
        Assertions.assertEquals("OK", com.jayway.jsonpath.JsonPath.read(budgetOf(t, m), "$.data.level"));
        time(lead, m, 10, 41000);
        budgets.runOnce();
        Assertions.assertEquals(3, notices(lead, m), "80% fires again after the budget was raised");
    }

    @Test
    void onlyPeopleWithAccessCanSeeOrSetItAndTheAmountMustBePositive() throws Exception {
        String owner = token(user("LAWYER"));
        String other = token(user("LAWYER"));
        String m = createMatter(owner, createClient(owner, name(), "Bud"), "Private");
        Assertions.assertEquals(404, mvc.perform(as(get("/api/v1/matters/" + m + "/budget"), other)).andReturn().getResponse().getStatus());
        Assertions.assertEquals(404, setBudget(other, m, "1000").getResponse().getStatus());
        Assertions.assertEquals(400, setBudget(owner, m, "0").getResponse().getStatus());
        Assertions.assertEquals(403, setBudget(token(user("RECEPTIONIST")), m, "1000").getResponse().getStatus());
        Assertions.assertEquals(200, setBudget(owner, m, "1000").getResponse().getStatus());
        Assertions.assertEquals(200, setBudget(owner, m, "null").getResponse().getStatus());
        Assertions.assertEquals("NONE", com.jayway.jsonpath.JsonPath.read(budgetOf(owner, m), "$.data.level"));
    }
}

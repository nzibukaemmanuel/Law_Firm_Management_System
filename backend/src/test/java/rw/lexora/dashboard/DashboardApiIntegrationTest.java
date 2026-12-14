package rw.lexora.dashboard;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import rw.lexora.support.ApiTestBase;

class DashboardApiIntegrationTest extends ApiTestBase {
    private String name() { return "Db" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    @Test
    void lawyerSeesOnlyOwnMattersAndNoFirmSections() throws Exception {
        String a = token(user("LAWYER"));
        String b = token(user("LAWYER"));
        createMatter(a, createClient(a, name(), "One"), "A1");
        createMatter(a, createClient(a, name(), "Two"), "A2");
        createMatter(b, createClient(b, name(), "Three"), "B1");

        mvc.perform(as(get("/api/v1/dashboard"), a)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.firmWide").value(false))
                .andExpect(jsonPath("$.data.matters.total").value(2))
                .andExpect(jsonPath("$.data.matters.byStatus[0].key").value("NEW"))
                .andExpect(jsonPath("$.data.workload").doesNotExist())
                .andExpect(jsonPath("$.data.conflictsAwaitingReview").doesNotExist())
                .andExpect(jsonPath("$.data.recentActivity.length()").value(2));
        mvc.perform(as(get("/api/v1/dashboard"), b)).andExpect(jsonPath("$.data.matters.total").value(1));
    }

    @Test
    void managingPartnerSeesFirmWideWorkloadAndConflictQueue() throws Exception {
        String lawyer = token(user("LAWYER"));
        createMatter(lawyer, createClient(lawyer, name(), "Firm"), "Firm matter");
        String mp = token(user("MANAGING_PARTNER"));
        mvc.perform(as(get("/api/v1/dashboard"), mp)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.firmWide").value(true))
                .andExpect(jsonPath("$.data.matters.total").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)))
                .andExpect(jsonPath("$.data.workload").isArray())
                .andExpect(jsonPath("$.data.conflictsAwaitingReview").isNumber())
                .andExpect(jsonPath("$.data.clients.total").value(org.hamcrest.Matchers.greaterThanOrEqualTo(1)));
    }

    @Test
    void receptionistGetsNoMatterFigures() throws Exception {
        String r = token(user("RECEPTIONIST"));
        mvc.perform(as(get("/api/v1/dashboard"), r)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.matters").doesNotExist())
                .andExpect(jsonPath("$.data.clients").exists())
                .andExpect(jsonPath("$.data.recentActivity.length()").value(0));
    }

    @Test
    void requiresAuthentication() throws Exception {
        mvc.perform(get("/api/v1/dashboard")).andExpect(status().isUnauthorized());
    }
}

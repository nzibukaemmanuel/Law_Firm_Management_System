package rw.lexora.audit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import rw.lexora.support.ApiTestBase;

class AuditApiIntegrationTest extends ApiTestBase {
    private String key() { return "Au" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private void seed(String action, String entityId, String outcome) {
        jdbc.update("insert into audit_log (actor_email, action, entity_type, entity_id, outcome, details) values (?, ?, 'PROBE', ?, ?, '{\"count\":3}'::jsonb)",
                "probe@example.test", action, entityId, outcome);
    }

    @Test
    void administratorCanReadAndFilterTheTrail() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String id = key();
        seed("PROBE_ONE", id, "SUCCESS");
        seed("PROBE_TWO", id, "FAILURE");
        mvc.perform(as(get("/api/v1/audit").param("entityId", id), admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.total").value(2))
                .andExpect(jsonPath("$.data.items[0].action").value("PROBE_TWO"));
        mvc.perform(as(get("/api/v1/audit").param("entityId", id).param("outcome", "failure"), admin))
                .andExpect(jsonPath("$.data.total").value(1)).andExpect(jsonPath("$.data.items[0].action").value("PROBE_TWO"));
        mvc.perform(as(get("/api/v1/audit").param("entityId", id).param("action", "one"), admin))
                .andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(as(get("/api/v1/audit").param("q", id), admin)).andExpect(jsonPath("$.data.total").value(2));
    }

    @Test
    void pagingAndWildcardsAreSafe() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String id = key();
        for (int i = 0; i < 3; i++) seed("PROBE_PAGE", id, "SUCCESS");
        mvc.perform(as(get("/api/v1/audit").param("entityId", id).param("size", "2").param("page", "1"), admin))
                .andExpect(jsonPath("$.data.total").value(3)).andExpect(jsonPath("$.data.items.length()").value(1));
        mvc.perform(as(get("/api/v1/audit").param("entityId", id).param("size", "100000"), admin))
                .andExpect(jsonPath("$.data.size").value(100));
        mvc.perform(as(get("/api/v1/audit").param("actor", "%"), admin)).andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void dateRangeIncludesTheWholeLastDay() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String id = key();
        seed("PROBE_DATE", id, "SUCCESS");
        String today = java.time.LocalDate.now(java.time.ZoneOffset.UTC).toString();
        mvc.perform(as(get("/api/v1/audit").param("entityId", id).param("from", today).param("to", today), admin))
                .andExpect(jsonPath("$.data.total").value(1));
        mvc.perform(as(get("/api/v1/audit").param("entityId", id).param("to", "2000-01-01"), admin))
                .andExpect(jsonPath("$.data.total").value(0));
    }

    @Test
    void facetsListActionsAndEntityTypes() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        seed("PROBE_FACET", key(), "SUCCESS");
        mvc.perform(as(get("/api/v1/audit/facets"), admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.actions[?(@=='PROBE_FACET')]").isNotEmpty())
                .andExpect(jsonPath("$.data.entityTypes[?(@=='PROBE')]").isNotEmpty());
    }

    @Test
    void onlyAuditReadersSeeTheTrailAndItCannotBeChanged() throws Exception {
        for (String role : new String[] {"LAWYER", "RECEPTIONIST", "ACCOUNTANT"}) {
            mvc.perform(as(get("/api/v1/audit"), token(user(role)))).andExpect(status().isForbidden());
        }
        mvc.perform(get("/api/v1/audit")).andExpect(status().isUnauthorized());
        String admin = token(user("ADMINISTRATOR"));
        mvc.perform(as(delete("/api/v1/audit"), admin)).andExpect(status().is4xxClientError());
        Assertions.assertThrows(Exception.class, () -> jdbc.update("delete from audit_log where entity_type = 'PROBE'"));
    }
}

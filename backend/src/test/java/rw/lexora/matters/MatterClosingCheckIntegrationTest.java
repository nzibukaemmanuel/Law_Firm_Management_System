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
}

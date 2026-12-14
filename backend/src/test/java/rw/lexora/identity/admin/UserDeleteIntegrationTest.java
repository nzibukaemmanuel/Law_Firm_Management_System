package rw.lexora.identity.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** An administrator can delete a mistaken account, but never their own, nor one that appears in other records. */
class UserDeleteIntegrationTest extends ApiTestBase {
    private String create(String admin, String role) throws Exception {
        String email = "del-" + UUID.randomUUID().toString().substring(0, 8) + "@test.rw";
        String body = mvc.perform(as(post("/api/v1/users"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'" + email + "','fullName':'Temp User','roleCodes':['" + role + "']}")))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.id");
    }

    @Test
    void administratorDeletesAnUnusedAccountAndTheTrailRemains() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String id = create(admin, "LAWYER");

        mvc.perform(as(delete("/api/v1/users/" + id), admin)).andExpect(status().isNoContent());
        mvc.perform(as(get("/api/v1/users/" + id), admin)).andExpect(status().isNotFound());
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action = 'USER_DELETED' and entity_id = ?",
                Long.class, id)).isEqualTo(1L);
    }

    @Test
    void cannotDeleteYourselfOrAnAccountWithHistoryAndOthersAreForbidden() throws Exception {
        User adminUser = user("ADMINISTRATOR");
        String admin = token(adminUser);
        mvc.perform(as(delete("/api/v1/users/" + adminUser.getId()), admin)).andExpect(status().isBadRequest());

        User lawyer = user("LAWYER");
        String lawyerToken = token(lawyer);
        createMatter(lawyerToken, createClient(lawyerToken, "Del" + UUID.randomUUID().toString().substring(0, 8), "Dl"),
                "History matter");
        mvc.perform(as(delete("/api/v1/users/" + lawyer.getId()), admin)).andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("USER_HAS_HISTORY"));
        mvc.perform(as(get("/api/v1/users/" + lawyer.getId()), admin)).andExpect(status().isOk());

        String victim = create(admin, "RECEPTIONIST");
        mvc.perform(as(delete("/api/v1/users/" + victim), lawyerToken)).andExpect(status().isForbidden());
    }
}

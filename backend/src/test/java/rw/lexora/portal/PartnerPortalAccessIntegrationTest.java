package rw.lexora.portal;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.support.ApiTestBase;

/** A Managing Partner manages a client's portal logins; a receptionist still cannot. */
class PartnerPortalAccessIntegrationTest extends ApiTestBase {
    @Test
    void aManagingPartnerCanInviteAndRevokeButAReceptionistCannot() throws Exception {
        String partner = token(user("MANAGING_PARTNER"));
        String receptionist = token(user("RECEPTIONIST"));
        String client = createClient(token(user("LAWYER")), "Pp" + UUID.randomUUID().toString().replace("-", "").substring(0, 10), "Partner");
        String email = "pp-" + UUID.randomUUID().toString().substring(0, 8) + "@client.rw";

        mvc.perform(as(get("/api/v1/clients/" + client + "/portal-users"), receptionist)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/clients/" + client + "/portal-users"), partner)).andExpect(status().isOk());
        String body = mvc.perform(as(post("/api/v1/clients/" + client + "/portal-users"), partner).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'%s','fullName':'Partner Invited'}".formatted(email)))).andExpect(status().isCreated())
                .andReturn().getResponse().getContentAsString();
        String id = JsonPath.read(body, "$.data.userId");
        mvc.perform(as(delete("/api/v1/clients/" + client + "/portal-users/" + id), partner)).andExpect(status().isOk());
        assertThat(jdbc.queryForObject("select status from users where id = ?::uuid", String.class, id)).isEqualTo("DISABLED");
    }
}

package rw.lexora.identity.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import rw.lexora.support.ApiTestBase;

/** With the sole-administrator setting on, nobody but the configured owner can be given the Administrator role. */
@TestPropertySource(properties = {"lexora.bootstrap.sole-administrator=true", "lexora.bootstrap.admin-email=owner@sole.test",
        "lexora.bootstrap.admin-password=Str0ngPassw0rd!"})
class SoleAdministratorIntegrationTest extends ApiTestBase {
    private String body(String email, String role) {
        return json("{'email':'%s','fullName':'Some Person','roleCodes':['%s']}".formatted(email, role));
    }

    @Test
    void theOwnerCreatesUsersWithAnyRoleExceptAdministrator() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        mvc.perform(as(post("/api/v1/users"), admin).contentType(MediaType.APPLICATION_JSON).content(body("a-" + UUID.randomUUID() + "@firm.rw", "ADMINISTRATOR")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("ADMIN_RESERVED"));
        String email = "l-" + UUID.randomUUID() + "@firm.rw";
        String id = read(mvc.perform(as(post("/api/v1/users"), admin).contentType(MediaType.APPLICATION_JSON).content(body(email, "LAWYER")))
                .andExpect(status().isCreated()).andReturn(), "$.data.id");
        mvc.perform(as(put("/api/v1/users/" + id + "/roles"), admin).contentType(MediaType.APPLICATION_JSON).content(json("{'roleCodes':['ADMINISTRATOR']}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("ADMIN_RESERVED"));
        mvc.perform(as(put("/api/v1/users/" + id + "/roles"), admin).contentType(MediaType.APPLICATION_JSON).content(json("{'roleCodes':['ACCOUNTANT']}")))
                .andExpect(status().isOk());
    }
}

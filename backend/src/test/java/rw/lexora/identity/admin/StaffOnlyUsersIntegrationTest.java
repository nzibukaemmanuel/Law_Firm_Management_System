package rw.lexora.identity.admin;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** The Users screens are for staff. A client's portal account lives on the client's page. */
class StaffOnlyUsersIntegrationTest extends ApiTestBase {
    private String name() { return "Stf" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private String invite(String staff, String clientId, String email) throws Exception {
        String body = mvc.perform(as(post("/api/v1/clients/" + clientId + "/portal-users"), staff)
                .contentType(MediaType.APPLICATION_JSON).content(json("{'email':'%s','fullName':'Portal Person'}".formatted(email))))
                .andExpect(status().isCreated()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.userId");
    }

    @Test
    void portalAccountsAreNotListedOrManageableAsStaff() throws Exception {
        User adminUser = user("ADMINISTRATOR");
        String admin = token(adminUser);
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Stf");
        String email = "portal-" + UUID.randomUUID().toString().substring(0, 8) + "@client.rw";
        String portalId = invite(lawyer, client, email);

        // not in the staff directory, even when searched for by its exact email; staff still are
        mvc.perform(as(get("/api/v1/users?q=" + email), admin)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(as(get("/api/v1/users?q=" + adminUser.getEmail()), admin))
                .andExpect(jsonPath("$.data.totalElements").value(1));

        // and none of the staff actions reach it
        mvc.perform(as(get("/api/v1/users/" + portalId), admin)).andExpect(status().isNotFound());
        mvc.perform(as(put("/api/v1/users/" + portalId), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'fullName':'Renamed'}"))).andExpect(status().isNotFound());
        mvc.perform(as(put("/api/v1/users/" + portalId + "/roles"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'roleCodes':['LAWYER']}"))).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/v1/users/" + portalId + "/status"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'status':'DISABLED'}"))).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/v1/users/" + portalId + "/invite"), admin)).andExpect(status().isNotFound());
        mvc.perform(as(delete("/api/v1/users/" + portalId), admin)).andExpect(status().isNotFound());

        // the client's page still manages it
        mvc.perform(as(get("/api/v1/clients/" + client + "/portal-users"), lawyer)).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].status").value("PENDING"));
    }

    @Test
    void staffScreensCannotGiveOrCreateTheClientRole() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        User colleague = user("LAWYER");
        mvc.perform(as(post("/api/v1/users"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'x-%s@test.rw','fullName':'Not Staff','roleCodes':['CLIENT']}".formatted(UUID.randomUUID().toString().substring(0, 8)))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("CLIENT_ROLE_NOT_ALLOWED"));
        mvc.perform(as(put("/api/v1/users/" + colleague.getId() + "/roles"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'roleCodes':['CLIENT']}"))).andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("CLIENT_ROLE_NOT_ALLOWED"));
    }

    @Test
    void invitationCanBeResentFromTheClientPageOnlyForThatClientsPendingUsers() throws Exception {
        String lawyer = token(user("LAWYER"));
        String client = createClient(lawyer, name(), "Rs");
        String other = createClient(lawyer, name(), "Other");
        String portalId = invite(lawyer, client, "rs-" + UUID.randomUUID().toString().substring(0, 8) + "@client.rw");

        mvc.perform(as(post("/api/v1/clients/" + client + "/portal-users/" + portalId + "/invite"), lawyer)).andExpect(status().isAccepted());
        mvc.perform(as(post("/api/v1/clients/" + other + "/portal-users/" + portalId + "/invite"), lawyer)).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/v1/clients/" + client + "/portal-users/" + portalId + "/invite"), token(user("RECEPTIONIST"))))
                .andExpect(status().isForbidden());

        jdbc.update("update users set status = 'ACTIVE' where id = ?::uuid", portalId);
        mvc.perform(as(post("/api/v1/clients/" + client + "/portal-users/" + portalId + "/invite"), lawyer)).andExpect(status().isConflict());
    }
}

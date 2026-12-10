package rw.lexora.clients;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

class ClientApiIntegrationTest extends ApiTestBase {

    private String uniqueName() { return "Zq" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    @Test
    void lawyerCreatesIndividualClientWithReference() throws Exception {
        String t = token(user("LAWYER"));
        mvc.perform(as(post("/api/v1/clients"), t).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'type':'INDIVIDUAL','firstName':'%s','lastName':'Mukamana','email':'a@b.rw'}"
                                .formatted(uniqueName()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.reference").value(org.hamcrest.Matchers.matchesPattern("CL-\\d{4}-\\d{5}")))
                .andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    void individualRequiresNames() throws Exception {
        String t = token(user("LAWYER"));
        mvc.perform(as(post("/api/v1/clients"), t).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'type':'INDIVIDUAL'}")))
                .andExpect(status().isBadRequest());
    }

    @Test
    void duplicateIsFlaggedAndCanBeConfirmed() throws Exception {
        String t = token(user("LAWYER"));
        String first = uniqueName();
        String body = json("{'type':'INDIVIDUAL','firstName':'%s','lastName':'Habimana','nationalId':'%s'}"
                .formatted(first, "1" + System.nanoTime()));
        mvc.perform(as(post("/api/v1/clients"), t).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isCreated());
        mvc.perform(as(post("/api/v1/clients"), t).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isConflict())
                .andExpect(jsonPath("$.error.code").value("DUPLICATE_SUSPECTED"))
                .andExpect(jsonPath("$.error.details").isNotEmpty());
        mvc.perform(as(post("/api/v1/clients?confirmDuplicate=true"), t).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isCreated());
    }

    @Test
    void receptionistCanRegisterButNotSeeMatters() throws Exception {
        User lawyer = user("LAWYER");
        String lt = token(lawyer);
        String clientId = createClient(lt, uniqueName(), "Uwase");
        createMatter(lt, clientId, "Contract dispute");

        String rt = token(user("RECEPTIONIST"));
        mvc.perform(as(get("/api/v1/clients/" + clientId), rt))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.matters").isEmpty());
        mvc.perform(as(get("/api/v1/matters"), rt)).andExpect(status().isForbidden());
    }

    @Test
    void archivingIsBlockedWhileClientHasOpenMatters() throws Exception {
        String lt = token(user("LAWYER"));
        String mp = token(user("MANAGING_PARTNER"));
        String clientId = createClient(lt, uniqueName(), "Ndayisaba");
        createMatter(lt, clientId, "Open matter");
        mvc.perform(as(post("/api/v1/clients/" + clientId + "/archive"), mp)).andExpect(status().isConflict());
    }

    @Test
    void emptyClientCanBeArchivedAndRestoredByAuthorisedRoleOnly() throws Exception {
        String lt = token(user("LAWYER"));
        String mp = token(user("MANAGING_PARTNER"));
        String clientId = createClient(lt, uniqueName(), "Kamali");
        mvc.perform(as(post("/api/v1/clients/" + clientId + "/archive"), lt)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/clients/" + clientId + "/archive"), mp))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ARCHIVED"));
        mvc.perform(as(post("/api/v1/clients/" + clientId + "/restore"), mp))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ACTIVE"));
    }

    @Test
    void unauthenticatedRequestsAreRejected() throws Exception {
        mvc.perform(get("/api/v1/clients")).andExpect(status().isUnauthorized());
    }

    @Test
    void creationIsAudited() throws Exception {
        User u = user("LAWYER");
        createClient(token(u), uniqueName(), "Audit");
        Long n = jdbc.queryForObject("select count(*) from audit_log where actor_email = ? and entity_type = 'CLIENT'",
                Long.class, u.getEmail());
        assertThat(n).isGreaterThanOrEqualTo(1);
    }
}

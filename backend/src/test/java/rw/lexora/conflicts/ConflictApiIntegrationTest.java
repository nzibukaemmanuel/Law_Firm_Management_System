package rw.lexora.conflicts;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.support.ApiTestBase;

class ConflictApiIntegrationTest extends ApiTestBase {

    private String uniq() { return "Kx" + UUID.randomUUID().toString().replace("-", "").substring(0, 12); }

    private String runCheck(String token, String subjectName, String role) throws Exception {
        return read(mvc.perform(as(post("/api/v1/conflicts/checks"), token).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'purpose':'Intake','subjects':[{'name':'%s','role':'%s'}]}".formatted(subjectName, role))))
                .andExpect(status().isCreated()).andReturn(), "$.data.id");
    }

    @Test
    void unknownNameFindsNoMatches() throws Exception {
        String t = token(user("LAWYER"));
        mvc.perform(as(post("/api/v1/conflicts/checks"), t).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'subjects':[{'name':'%s','role':'OPPOSING_PARTY'}]}".formatted(uniq()))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("NO_MATCHES"))
                .andExpect(jsonPath("$.data.reference").value(org.hamcrest.Matchers.matchesPattern("CC-\\d{4}-\\d{5}")));
    }

    @Test
    void existingClientAndOpposingPartyAreFlagged() throws Exception {
        String t = token(user("LAWYER"));
        String distinct = uniq();
        String clientId = createClient(t, distinct, "Holdings");
        String matterId = createMatter(t, clientId, "Existing matter");
        String opposing = "Opposing" + uniq();
        mvc.perform(as(post("/api/v1/matters/" + matterId + "/parties"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'type':'OPPOSING_PARTY','name':'%s'}".formatted(opposing)))).andExpect(status().isCreated());

        // a new prospective client with the same name as an existing client
        mvc.perform(as(post("/api/v1/conflicts/checks"), t).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'subjects':[{'name':'%s Holdings','role':'PROSPECTIVE_CLIENT'}]}".formatted(distinct))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.status").value("PENDING_REVIEW"))
                .andExpect(jsonPath("$.data.matches[0].entityType").value("CLIENT"));

        // someone previously opposed on another matter now wants to become a client
        mvc.perform(as(post("/api/v1/conflicts/checks"), t).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'subjects':[{'name':'%s','role':'PROSPECTIVE_CLIENT'}]}".formatted(opposing))))
                .andExpect(jsonPath("$.data.matches[0].entityType").value("MATTER_PARTY"))
                .andExpect(jsonPath("$.data.matches[0].matterReference").isNotEmpty());
    }

    @Test
    void onlyReviewerCanRecordDecisionAndConflictNeedsNotes() throws Exception {
        String lawyer = token(user("LAWYER"));
        String mp = token(user("MANAGING_PARTNER"));
        String name = uniq();
        createClient(lawyer, name, "Same");
        String id = runCheck(lawyer, name + " Same", "PROSPECTIVE_CLIENT");
        String body = json("{'decision':'NO_CONFLICT'}");

        mvc.perform(as(post("/api/v1/conflicts/checks/" + id + "/review"), lawyer)
                .contentType(MediaType.APPLICATION_JSON).content(body)).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/conflicts/checks/" + id + "/review"), mp).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'decision':'CONFLICT_EXISTS'}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("NOTES_REQUIRED"));
        mvc.perform(as(post("/api/v1/conflicts/checks/" + id + "/review"), mp).contentType(MediaType.APPLICATION_JSON)
                        .content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("REVIEWED"));
        mvc.perform(as(post("/api/v1/conflicts/checks/" + id + "/review"), mp).contentType(MediaType.APPLICATION_JSON)
                .content(body)).andExpect(status().isConflict());
    }

    @Test
    void checksArePrivateToTheirRequesterUnlessReviewer() throws Exception {
        String a = token(user("LAWYER"));
        String b = token(user("LAWYER"));
        String mp = token(user("MANAGING_PARTNER"));
        String id = runCheck(a, uniq(), "OPPOSING_PARTY");
        mvc.perform(as(get("/api/v1/conflicts/checks/" + id), a)).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/conflicts/checks/" + id), b)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/conflicts/checks/" + id), mp)).andExpect(status().isOk());
    }

    @Test
    void matterCanOnlyReferenceAClearedCheck() throws Exception {
        String lawyer = token(user("LAWYER"));
        String mp = token(user("MANAGING_PARTNER"));
        String name = uniq();
        String clientId = createClient(lawyer, name, "Case");
        String pending = runCheck(lawyer, name + " Case", "PROSPECTIVE_CLIENT");
        String category = firstCategoryId(lawyer);
        String req = "{'title':'T','clientId':'%s','categoryId':'%s','conflictCheckId':'%s'}";

        mvc.perform(as(post("/api/v1/matters"), lawyer).contentType(MediaType.APPLICATION_JSON)
                        .content(json(req.formatted(clientId, category, pending))))
                .andExpect(status().isConflict()).andExpect(jsonPath("$.error.code").value("CONFLICT_NOT_CLEARED"));

        mvc.perform(as(post("/api/v1/conflicts/checks/" + pending + "/review"), mp)
                .contentType(MediaType.APPLICATION_JSON).content(json("{'decision':'NO_CONFLICT'}"))).andExpect(status().isOk());
        mvc.perform(as(post("/api/v1/matters"), lawyer).contentType(MediaType.APPLICATION_JSON)
                        .content(json(req.formatted(clientId, category, pending))))
                .andExpect(status().isCreated())
                .andExpect(jsonPath("$.data.conflictCheck.decision").value("NO_CONFLICT"));
    }

    @Test
    void matterNeedsAConflictCheckUnlessAPartnerOverrides() throws Exception {
        String lawyer = token(user("LAWYER"));
        String mp = token(user("MANAGING_PARTNER"));
        String clientId = createClient(lawyer, uniq(), "Override");
        String category = firstCategoryId(lawyer);
        String base = "{'title':'T','clientId':'%s','categoryId':'%s'%s}";

        mvc.perform(as(post("/api/v1/matters"), lawyer).contentType(MediaType.APPLICATION_JSON)
                        .content(json(base.formatted(clientId, category, ""))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("CONFLICT_CHECK_REQUIRED"));

        // A lawyer cannot override, even with a reason.
        mvc.perform(as(post("/api/v1/matters"), lawyer).contentType(MediaType.APPLICATION_JSON)
                        .content(json(base.formatted(clientId, category, ",'conflictOverrideReason':'urgent'"))))
                .andExpect(status().isForbidden());

        // A blank reason is the same as no reason.
        mvc.perform(as(post("/api/v1/matters"), mp).contentType(MediaType.APPLICATION_JSON)
                        .content(json(base.formatted(clientId, category, ",'conflictOverrideReason':'  '"))))
                .andExpect(status().isBadRequest());

        mvc.perform(as(post("/api/v1/matters"), mp).contentType(MediaType.APPLICATION_JSON)
                        .content(json(base.formatted(clientId, category, ",'conflictOverrideReason':'Existing client, checked by hand'"))))
                .andExpect(status().isCreated());
        Integer audited = jdbc.queryForObject(
                "select count(*) from audit_log where action = 'MATTER_CONFLICT_OVERRIDDEN'", Integer.class);
        org.assertj.core.api.Assertions.assertThat(audited).isGreaterThanOrEqualTo(1);
    }

    @Test
    void receptionistCannotRunConflictChecks() throws Exception {
        String r = token(user("RECEPTIONIST"));
        mvc.perform(as(post("/api/v1/conflicts/checks"), r).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'subjects':[{'name':'X Y','role':'OTHER'}]}"))).andExpect(status().isForbidden());
    }
}

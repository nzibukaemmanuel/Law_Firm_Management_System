package rw.lexora.matters;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

class MatterApiIntegrationTest extends ApiTestBase {

    private String name() { return "Mt" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    @Test
    void creatorBecomesLeadAndMatterGetsReference() throws Exception {
        User lawyer = user("LAWYER");
        String t = token(lawyer);
        String client = createClient(t, name(), "Client");
        String id = createMatter(t, client, "Land title dispute");
        mvc.perform(as(get("/api/v1/matters/" + id), t))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.reference").value(org.hamcrest.Matchers.matchesPattern("MT-\\d{4}-\\d{5}")))
                .andExpect(jsonPath("$.data.status").value("NEW"))
                .andExpect(jsonPath("$.data.lawyers[0].role").value("LEAD"))
                .andExpect(jsonPath("$.data.access.canWrite").value(true));
    }

    @Test
    void unassignedLawyerCannotSeeMatterAndGetsNotFound() throws Exception {
        String owner = token(user("LAWYER"));
        String other = token(user("LAWYER"));
        String id = createMatter(owner, createClient(owner, name(), "A"), "Private matter");
        mvc.perform(as(get("/api/v1/matters/" + id), other)).andExpect(status().isNotFound());
        mvc.perform(as(get("/api/v1/matters/" + id + "/timeline"), other)).andExpect(status().isNotFound());
        mvc.perform(as(put("/api/v1/matters/" + id), other).contentType(MediaType.APPLICATION_JSON)
                .content("{}")).andExpect(status().is4xxClientError());
    }

    @Test
    void listIsFilteredByAssignmentButManagingPartnerSeesAll() throws Exception {
        String owner = token(user("LAWYER"));
        String other = token(user("LAWYER"));
        String mp = token(user("MANAGING_PARTNER"));
        String title = "Unique" + name();
        String id = createMatter(owner, createClient(owner, name(), "B"), title);
        mvc.perform(as(get("/api/v1/matters?q=" + title), owner))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1));
        mvc.perform(as(get("/api/v1/matters?q=" + title), other))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(as(get("/api/v1/matters?q=" + title), mp))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.totalElements").value(1));
        mvc.perform(as(get("/api/v1/matters/" + id), mp)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.access.canWrite").value(false));
    }

    @Test
    void statusTransitionsAreEnforcedAndClosingNeedsReason() throws Exception {
        String t = token(user("LAWYER"));
        String id = createMatter(t, createClient(t, name(), "C"), "Transitions");
        String url = "/api/v1/matters/" + id + "/status";
        mvc.perform(as(post(url), t).contentType(MediaType.APPLICATION_JSON).content(json("{'status':'ARCHIVED'}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("INVALID_TRANSITION"));
        mvc.perform(as(post(url), t).contentType(MediaType.APPLICATION_JSON).content(json("{'status':'ACTIVE'}")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.status").value("ACTIVE"));
        mvc.perform(as(post(url), t).contentType(MediaType.APPLICATION_JSON).content(json("{'status':'CLOSED'}")))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("REASON_REQUIRED"));
        mvc.perform(as(post(url), t).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'status':'CLOSED','reason':'Settled'}")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.closureReason").value("Settled"));
        mvc.perform(as(get("/api/v1/matters/" + id + "/timeline"), t))
                .andExpect(jsonPath("$.data.length()").value(3));
    }

    @Test
    void privilegedNotesAreHiddenFromUsersWithoutLegalNotesPermission() throws Exception {
        User lawyer = user("LAWYER");
        String lt = token(lawyer);
        String id = createMatter(lt, createClient(lt, name(), "D"), "Notes");
        mvc.perform(as(post("/api/v1/matters/" + id + "/events"), lt).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'type':'NOTE','title':'Strategy','body':'Secret plan'}")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.privileged").value(true));

        // A managing partner (no LEGAL_NOTES_READ for a matter they are not on) can read the matter,
        // but privileged content must not be in the timeline unless the permission is held.
        String mp = token(user("MANAGING_PARTNER"));
        String body = mvc.perform(as(get("/api/v1/matters/" + id + "/timeline"), mp)).andReturn()
                .getResponse().getContentAsString();
        boolean mpHasNotes = jdbc.queryForObject("""
                select count(*) > 0 from role_permissions rp join roles r on r.id = rp.role_id
                join permissions p on p.id = rp.permission_id
                where r.code = 'MANAGING_PARTNER' and p.code = 'LEGAL_NOTES_READ'""", Boolean.class);
        assertThat(body.contains("Secret plan")).isEqualTo(mpHasNotes);

        String acc = token(user("ACCOUNTANT"));
        mvc.perform(as(get("/api/v1/matters/" + id + "/timeline"), acc)).andExpect(status().is4xxClientError());
    }

    @Test
    void writerWithoutLegalNotesPermissionCannotRecordPrivilegedNotes() throws Exception {
        // custom role: may read/write matters but holds no LEGAL_NOTES_* permission
        String code = "ASSISTANT_" + UUID.randomUUID().toString().substring(0, 8).toUpperCase();
        jdbc.update("insert into roles (code, name, description, system_role) values (?, 'Assistant', 'test', false)", code);
        jdbc.update("""
                insert into role_permissions (role_id, permission_id)
                select r.id, p.id from roles r, permissions p
                where r.code = ? and p.code in ('MATTER_READ', 'MATTER_WRITE')""", code);
        User assistant = user(code);
        User lawyer = user("LAWYER");
        String lt = token(lawyer);
        String id = createMatter(lt, createClient(lt, name(), "E"), "Assistant notes");
        mvc.perform(as(put("/api/v1/matters/" + id + "/lawyers"), lt).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'leadUserId':'%s','supportingUserIds':['%s']}".formatted(lawyer.getId(), assistant.getId()))))
                .andExpect(status().isOk());

        String at = token(assistant);
        mvc.perform(as(post("/api/v1/matters/" + id + "/events"), at).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'type':'NOTE','title':'x','privileged':true}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/matters/" + id + "/events"), at).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'type':'MILESTONE','title':'Filed','privileged':false}")))
                .andExpect(status().isCreated());
    }

    @Test
    void onlyAssignPermissionOrLeadMayReassignLawyers() throws Exception {
        User owner = user("LAWYER");
        User second = user("LAWYER");
        String ot = token(owner);
        String id = createMatter(ot, createClient(ot, name(), "F"), "Reassign");
        String body = json("{'leadUserId':'%s','supportingUserIds':['%s']}".formatted(owner.getId(), second.getId()));
        mvc.perform(as(put("/api/v1/matters/" + id + "/lawyers"), ot).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.lawyers.length()").value(2));
        // the supporting lawyer can now read but is neither lead nor holds MATTER_ASSIGN
        String st = token(second);
        mvc.perform(as(get("/api/v1/matters/" + id), st)).andExpect(status().isOk());
        mvc.perform(as(put("/api/v1/matters/" + id + "/lawyers"), st).contentType(MediaType.APPLICATION_JSON).content(body))
                .andExpect(status().isForbidden());
    }

    @Test
    void administratorReassigningMovesOpenTasksAndNotifiesEveryone() throws Exception {
        User first = user("LAWYER");
        User second = user("LAWYER");
        User newLead = user("LAWYER");
        String ft = token(first);
        String id = createMatter(ft, createClient(ft, name(), "R"), "Reassign work");
        mvc.perform(as(put("/api/v1/matters/" + id + "/lawyers"), ft).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'leadUserId':'%s','supportingUserIds':['%s']}".formatted(first.getId(), second.getId()))))
                .andExpect(status().isOk());
        for (String title : new String[] {"Open one", "Done one"}) {
            mvc.perform(as(post("/api/v1/tasks"), ft).contentType(MediaType.APPLICATION_JSON)
                    .content(json("{'title':'%s','assigneeId':'%s','matterId':'%s'}".formatted(title, second.getId(), id))))
                    .andExpect(status().isCreated());
        }
        jdbc.update("update tasks set status = 'DONE' where title = 'Done one' and matter_id = ?::uuid", id);

        String at = token(user("ADMINISTRATOR"));
        mvc.perform(as(put("/api/v1/matters/" + id + "/lawyers"), at).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'leadUserId':'%s','moveOpenTasks':true}".formatted(newLead.getId()))))
                .andExpect(status().isOk());

        assertThat(jdbc.queryForObject("select assignee_id::text from tasks where title = 'Open one' and matter_id = ?::uuid",
                String.class, id)).isEqualTo(newLead.getId().toString());
        assertThat(jdbc.queryForObject("select assignee_id::text from tasks where title = 'Done one' and matter_id = ?::uuid",
                String.class, id)).isEqualTo(second.getId().toString());
        assertThat(jdbc.queryForObject("select count(*) from notifications where user_id = ? and kind = 'MATTER_ASSIGNED'",
                Integer.class, newLead.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from notifications where user_id = ? and kind = 'MATTER_UNASSIGNED'",
                Integer.class, second.getId())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select count(*) from notifications where user_id = ? and kind = 'MATTER_UNASSIGNED'",
                Integer.class, first.getId())).isEqualTo(1);
    }

    @Test
    void cannotAssignUserWhoCannotLead() throws Exception {
        User owner = user("LAWYER");
        String ot = token(owner);
        String id = createMatter(ot, createClient(ot, name(), "G"), "Bad assignee");
        User receptionist = user("RECEPTIONIST");
        mvc.perform(as(put("/api/v1/matters/" + id + "/lawyers"), ot).contentType(MediaType.APPLICATION_JSON)
                        .content(json("{'leadUserId':'%s'}".formatted(receptionist.getId()))))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("INVALID_ASSIGNEE"));
    }

    @Test
    void partiesCanBeAddedAndRemoved() throws Exception {
        String t = token(user("LAWYER"));
        String id = createMatter(t, createClient(t, name(), "H"), "Parties");
        String partyId = read(mvc.perform(as(post("/api/v1/matters/" + id + "/parties"), t)
                .contentType(MediaType.APPLICATION_JSON)
                .content(json("{'type':'OPPOSING_PARTY','name':'Acme Ltd'}"))).andExpect(status().isCreated()).andReturn(),
                "$.data.id");
        mvc.perform(as(get("/api/v1/matters/" + id), t)).andExpect(jsonPath("$.data.parties.length()").value(1));
        mvc.perform(as(delete("/api/v1/matters/" + id + "/parties/" + partyId), t)).andExpect(status().isNoContent());
        mvc.perform(as(get("/api/v1/matters/" + id), t)).andExpect(jsonPath("$.data.parties.length()").value(0));
    }
}

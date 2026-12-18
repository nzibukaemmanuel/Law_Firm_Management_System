package rw.lexora.matters;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.ResultActions;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

class BulkReassignApiIntegrationTest extends ApiTestBase {
    private String name() { return "Bk" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private ResultActions bulk(String token, String body) throws Exception {
        return mvc.perform(as(post("/api/v1/matters/bulk-reassign"), token).contentType(MediaType.APPLICATION_JSON).content(json(body)));
    }

    private String leadOf(String matterId) {
        return jdbc.queryForObject("select user_id::text from matter_assignments where matter_id = ?::uuid and role = 'LEAD'", String.class, matterId);
    }

    @Test
    void administratorHandsSeveralMattersToANewLead() throws Exception {
        User owner = user("LAWYER");
        User next = user("LAWYER");
        String ot = token(owner);
        String client = createClient(ot, name(), "Bulk");
        String m1 = createMatter(ot, client, "Bulk one");
        String m2 = createMatter(ot, client, "Bulk two");
        bulk(token(user("ADMINISTRATOR")), "{'matterIds':['%s','%s'],'newLeadUserId':'%s','keepPreviousLead':true}".formatted(m1, m2, next.getId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.done").value(2)).andExpect(jsonPath("$.data.failed").value(0));
        Assertions.assertEquals(next.getId().toString(), leadOf(m1));
        Assertions.assertEquals(next.getId().toString(), leadOf(m2));
        Integer stays = jdbc.queryForObject("select count(*) from matter_assignments where matter_id = ?::uuid and user_id = ? and role = 'SUPPORTING'", Integer.class, m1, owner.getId());
        Assertions.assertEquals(1, stays);
        mvc.perform(as(get("/api/v1/matters/" + m1), token(next))).andExpect(status().isOk());
    }

    @Test
    void supportingLawyersStayAndTheHandOverIsAudited() throws Exception {
        User owner = user("LAWYER");
        User helper = user("LAWYER");
        User next = user("LAWYER");
        String ot = token(owner);
        String m = createMatter(ot, createClient(ot, name(), "Keep"), "Keeps helper");
        mvc.perform(as(put("/api/v1/matters/" + m + "/lawyers"), ot).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'leadUserId':'%s','supportingUserIds':['%s']}".formatted(owner.getId(), helper.getId())))).andExpect(status().isOk());
        bulk(ot, "{'matterIds':['%s'],'newLeadUserId':'%s'}".formatted(m, next.getId())).andExpect(jsonPath("$.data.done").value(1));
        Integer kept = jdbc.queryForObject("select count(*) from matter_assignments where matter_id = ?::uuid and user_id = ? and role = 'SUPPORTING'", Integer.class, m, helper.getId());
        Integer oldLeadLeft = jdbc.queryForObject("select count(*) from matter_assignments where matter_id = ?::uuid and user_id = ?", Integer.class, m, owner.getId());
        Assertions.assertEquals(1, kept);
        Assertions.assertEquals(0, oldLeadLeft);
        Integer audited = jdbc.queryForObject("select count(*) from audit_log where action = 'MATTERS_BULK_REASSIGNED' and details->>'newLead' = ?", Integer.class, next.getId().toString());
        Assertions.assertEquals(1, audited);
    }

    @Test
    void oneMatterThatCannotMoveDoesNotStopTheOthers() throws Exception {
        User owner = user("LAWYER");
        User other = user("LAWYER");
        User next = user("LAWYER");
        String ot = token(owner);
        String mine = createMatter(ot, createClient(ot, name(), "Mix"), "Mine");
        String ots = token(other);
        String theirs = createMatter(ots, createClient(ots, name(), "Mix"), "Theirs");
        // a lead may only move matters that are theirs
        bulk(ot, "{'matterIds':['%s','%s'],'newLeadUserId':'%s'}".formatted(mine, theirs, next.getId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.done").value(1)).andExpect(jsonPath("$.data.failed").value(1))
                .andExpect(jsonPath("$.data.items[?(@.done==false)].message").isNotEmpty());
        Assertions.assertEquals(next.getId().toString(), leadOf(mine));
        Assertions.assertEquals(other.getId().toString(), leadOf(theirs));
    }

    @Test
    void handOverEveryOpenMatterOfALawyerWhoIsLeaving() throws Exception {
        User leaving = user("LAWYER");
        User next = user("LAWYER");
        String lt = token(leaving);
        String client = createClient(lt, name(), "Leave");
        String open = createMatter(lt, client, "Open one");
        String closed = createMatter(lt, client, "Closed one");
        jdbc.update("update matters set status = 'CLOSED' where id = ?::uuid", closed);
        bulk(token(user("ADMINISTRATOR")), "{'fromUserId':'%s','newLeadUserId':'%s','moveOpenTasks':true}".formatted(leaving.getId(), next.getId()))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.done").value(1));
        Assertions.assertEquals(next.getId().toString(), leadOf(open));
        Assertions.assertEquals(leaving.getId().toString(), leadOf(closed));
    }

    @Test
    void alreadyLedMattersAreReportedAndBadRequestsRefused() throws Exception {
        User owner = user("LAWYER");
        String ot = token(owner);
        String m = createMatter(ot, createClient(ot, name(), "Same"), "Same lead");
        bulk(ot, "{'matterIds':['%s'],'newLeadUserId':'%s'}".formatted(m, owner.getId()))
                .andExpect(jsonPath("$.data.done").value(0)).andExpect(jsonPath("$.data.items[0].message").value("Already led by this lawyer"));
        bulk(ot, "{'newLeadUserId':'%s'}".formatted(owner.getId())).andExpect(status().isBadRequest());
        bulk(ot, "{'matterIds':['%s'],'fromUserId':'%s','newLeadUserId':'%s'}".formatted(m, owner.getId(), owner.getId())).andExpect(status().isBadRequest());
        bulk(ot, "{'matterIds':['%s'],'newLeadUserId':'%s'}".formatted(m, user("RECEPTIONIST").getId())).andExpect(status().is4xxClientError());
    }

    @Test
    void tooManyMattersAndMissingPermissionAreRefused() throws Exception {
        User next = user("LAWYER");
        StringBuilder ids = new StringBuilder();
        for (int i = 0; i < 101; i++) ids.append(i == 0 ? "" : ",").append("'").append(UUID.randomUUID()).append("'");
        bulk(token(user("ADMINISTRATOR")), "{'matterIds':[%s],'newLeadUserId':'%s'}".formatted(ids, next.getId())).andExpect(status().isBadRequest());
        bulk(token(user("RECEPTIONIST")), "{'matterIds':['%s'],'newLeadUserId':'%s'}".formatted(UUID.randomUUID(), next.getId())).andExpect(status().isForbidden());
        mvc.perform(post("/api/v1/matters/bulk-reassign").contentType(MediaType.APPLICATION_JSON).content("{}")).andExpect(status().isUnauthorized());
    }
}

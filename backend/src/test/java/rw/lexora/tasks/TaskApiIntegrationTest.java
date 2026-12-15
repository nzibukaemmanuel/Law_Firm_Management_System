package rw.lexora.tasks;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

class TaskApiIntegrationTest extends ApiTestBase {
    private String name() { return "Tsk" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult create(String token, String assignee, String matterId, String due) throws Exception {
        return mvc.perform(as(post("/api/v1/tasks"), token).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'Draft pleading','assigneeId':'%s',%s'dueDate':%s}".formatted(assignee,
                        matterId == null ? "" : "'matterId':'" + matterId + "',", due == null ? "null" : "'" + due + "'"))))
                .andReturn();
    }

    @Test
    void assigneeSeesTaskChangesStatusAndCreatorIsNotified() throws Exception {
        User creator = user("LAWYER");
        User assignee = user("LAWYER");
        String ct = token(creator);
        String matter = createMatter(ct, createClient(ct, name(), "Tk"), "Task matter");
        mvc.perform(as(put("/api/v1/matters/" + matter + "/lawyers"), ct).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'leadUserId':'%s','supportingUserIds':['%s']}".formatted(creator.getId(), assignee.getId()))))
                .andExpect(status().isOk());
        MvcResult r = create(ct, assignee.getId().toString(), matter, LocalDate.now().plusDays(3).toString());
        Assertions.assertEquals(201, r.getResponse().getStatus());
        String id = read(r, "$.data.id");

        String at = token(assignee);
        mvc.perform(as(get("/api/v1/tasks?scope=mine"), at)).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(as(get("/api/v1/notifications"), at)).andExpect(jsonPath("$.data.items[0].kind").value("TASK_ASSIGNED"));
        mvc.perform(as(post("/api/v1/tasks/" + id + "/status"), at).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'status':'DONE'}"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.status").value("DONE")).andExpect(jsonPath("$.data.completedAt").exists())
;
        mvc.perform(as(get("/api/v1/notifications"), ct)).andExpect(jsonPath("$.data.items[0].kind").value("TASK_STATUS"));
    }

    @Test
    void assigneeOfAPersonalTaskCanChangeStatusButNotRewriteIt() throws Exception {
        User creator = user("LAWYER");
        User assignee = user("LAWYER");
        String id = read(create(token(creator), assignee.getId().toString(), null, null), "$.data.id");
        String at = token(assignee);
        mvc.perform(as(put("/api/v1/tasks/" + id), at).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'Hijack','assigneeId':'%s'}".formatted(assignee.getId())))).andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/tasks/" + id + "/status"), at).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'status':'IN_PROGRESS'}"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.canEdit").value(false));
    }

    @Test
    void listMarksEachTaskWithItsOwnPermissions() throws Exception {
        User other = user("LAWYER");
        User me = user("LAWYER");
        String mine = read(create(token(me), me.getId().toString(), null, null), "$.data.id");
        String given = read(create(token(other), me.getId().toString(), null, null), "$.data.id");
        // The list is built in one query now; every row must still carry flags worked out for that row alone.
        mvc.perform(as(get("/api/v1/tasks?scope=mine"), token(me))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[?(@.id=='%s')].canEdit".formatted(mine)).value(true))
                .andExpect(jsonPath("$.data[?(@.id=='%s')].canEdit".formatted(given)).value(false))
                .andExpect(jsonPath("$.data[?(@.id=='%s')].canChangeStatus".formatted(given)).value(true))
                .andExpect(jsonPath("$.data[?(@.id=='%s')].createdByName".formatted(given)).exists())
                .andExpect(jsonPath("$.data[?(@.id=='%s')].assigneeName".formatted(mine)).exists());
    }

    private void addTask(String token, String assignee, String title) throws Exception {
        mvc.perform(as(post("/api/v1/tasks"), token).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'%s','assigneeId':'%s'}".formatted(title, assignee)))).andExpect(status().isCreated());
    }

    @Test
    void pagedListCountsPagesAndSearches() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        String id = me.getId().toString();
        addTask(t, id, "Draft the lease for Kigali");
        addTask(t, id, "File the appeal");
        addTask(t, id, "Review lease terms");

        mvc.perform(as(get("/api/v1/tasks/page?scope=mine&size=2&page=0"), t)).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.totalElements").value(3)).andExpect(jsonPath("$.data.totalPages").value(2))
                .andExpect(jsonPath("$.data.items.length()").value(2));
        mvc.perform(as(get("/api/v1/tasks/page?scope=mine&size=2&page=1"), t))
                .andExpect(jsonPath("$.data.items.length()").value(1)).andExpect(jsonPath("$.data.page").value(1));
        // every word must match; case does not matter
        mvc.perform(as(get("/api/v1/tasks/page?scope=mine&q=LEASE"), t)).andExpect(jsonPath("$.data.totalElements").value(2));
        mvc.perform(as(get("/api/v1/tasks/page?scope=mine&q=lease kigali"), t)).andExpect(jsonPath("$.data.totalElements").value(1));
        mvc.perform(as(get("/api/v1/tasks/page?scope=mine&q=" + me.getFullName().split(" ")[0]), t))
                .andExpect(jsonPath("$.data.totalElements").value(3));
        // wildcard characters are searched literally
        mvc.perform(as(get("/api/v1/tasks/page?scope=mine&q=%"), t)).andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(as(get("/api/v1/tasks/page?scope=mine&q=nothing like this"), t))
                .andExpect(jsonPath("$.data.totalElements").value(0)).andExpect(jsonPath("$.data.items.length()").value(0));
    }

    @Test
    void pagedListOnlyShowsWhatTheCallerMaySee() throws Exception {
        User a = user("LAWYER");
        User b = user("LAWYER");
        addTask(token(a), a.getId().toString(), "Private to A");
        mvc.perform(as(get("/api/v1/tasks/page?scope=all"), token(b))).andExpect(jsonPath("$.data.totalElements").value(0));
        mvc.perform(as(get("/api/v1/tasks/page?scope=all"), token(a))).andExpect(jsonPath("$.data.totalElements").value(1));
    }

    @Test
    void pagedListRejectsBadPagingAndFilters() throws Exception {
        String t = token(user("LAWYER"));
        mvc.perform(as(get("/api/v1/tasks/page?size=0"), t)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/tasks/page?size=101"), t)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/tasks/page?page=-1"), t)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/tasks/page?priority=SOON"), t)).andExpect(status().isBadRequest());
    }

    @Test
    void commentsAreVisibleToThoseWhoCanSeeTheTask() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        String id = read(create(t, me.getId().toString(), null, null), "$.data.id");
        mvc.perform(as(post("/api/v1/tasks/" + id + "/comments"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'body':'Started'}"))).andExpect(status().isCreated());
        mvc.perform(as(get("/api/v1/tasks/" + id), t)).andExpect(jsonPath("$.data.comments.length()").value(1));
        mvc.perform(as(get("/api/v1/tasks/" + id), token(user("LAWYER")))).andExpect(status().isNotFound());
        mvc.perform(as(post("/api/v1/tasks/" + id + "/comments"), token(user("LAWYER")))
                .contentType(MediaType.APPLICATION_JSON).content(json("{'body':'Snoop'}"))).andExpect(status().isNotFound());
    }

    @Test
    void cannotAssignToSomeoneWhoCannotSeeTheMatterOrHasNoTaskAccess() throws Exception {
        User owner = user("LAWYER");
        String t = token(owner);
        String matter = createMatter(t, createClient(t, name(), "Scope"), "Scope matter");
        Assertions.assertEquals("INVALID_ASSIGNEE", read(create(t, user("LAWYER").getId().toString(), matter, null), "$.error.code"));
        Assertions.assertEquals("INVALID_ASSIGNEE", read(create(t, user("ACCOUNTANT").getId().toString(), null, null), "$.error.code"));
        Assertions.assertEquals(404, create(token(user("LAWYER")), owner.getId().toString(), matter, null).getResponse().getStatus());
    }

    @Test
    void overdueFilterAndFlag() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        create(t, me.getId().toString(), null, LocalDate.now().minusDays(5).toString());
        create(t, me.getId().toString(), null, LocalDate.now().plusDays(5).toString());
        mvc.perform(as(get("/api/v1/tasks?overdue=true"), t)).andExpect(jsonPath("$.data.length()").value(1))
                .andExpect(jsonPath("$.data[0].overdue").value(true));
        mvc.perform(as(get("/api/v1/tasks?scope=mine"), t)).andExpect(jsonPath("$.data.length()").value(2));
    }

    @Test
    void receptionistHasNoTasksAndAnonymousIsRejected() throws Exception {
        mvc.perform(as(get("/api/v1/tasks"), token(user("RECEPTIONIST")))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/tasks")).andExpect(status().isUnauthorized());
    }

    @Test
    void filtersByPriorityAndDueDateRange() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        for (String[] x : new String[][] {{"URGENT", "2031-03-05"}, {"LOW", "2031-03-10"}, {"URGENT", "2031-04-20"}, {"URGENT", null}}) {
            MvcResult r = mvc.perform(as(post("/api/v1/tasks"), t).contentType(MediaType.APPLICATION_JSON).content(json(
                    "{'title':'T','assigneeId':'%s','priority':'%s','dueDate':%s}".formatted(me.getId(), x[0], x[1] == null ? "null" : "'" + x[1] + "'")))).andReturn();
            Assertions.assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        }
        mvc.perform(as(get("/api/v1/tasks?priority=urgent"), t)).andExpect(jsonPath("$.data.length()").value(3));
        mvc.perform(as(get("/api/v1/tasks?dueFrom=2031-03-01&dueTo=2031-03-31"), t)).andExpect(jsonPath("$.data.length()").value(2));
        mvc.perform(as(get("/api/v1/tasks?priority=URGENT&dueFrom=2031-03-01&dueTo=2031-03-31"), t)).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(as(get("/api/v1/tasks?dueFrom=2031-04-01"), t)).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(as(get("/api/v1/tasks?dueTo=2031-03-07"), t)).andExpect(jsonPath("$.data.length()").value(1));
        mvc.perform(as(get("/api/v1/tasks?dueFrom=2031-05-01&dueTo=2031-04-01"), t)).andExpect(status().isBadRequest());
        mvc.perform(as(get("/api/v1/tasks?priority=nope"), t)).andExpect(status().isBadRequest());
    }
}

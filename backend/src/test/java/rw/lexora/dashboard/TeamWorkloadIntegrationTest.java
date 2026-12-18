package rw.lexora.dashboard;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** The firm-wide workload shows what each lawyer carries, not only how many matters. */
class TeamWorkloadIntegrationTest extends ApiTestBase {
    private String uniq() { return "Wl" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    /** The workload row of one lawyer as the managing partner sees it, or null. */
    private Map<String, Object> row(User lawyer) throws Exception {
        String mp = token(user("MANAGING_PARTNER"));
        String body = mvc.perform(as(get("/api/v1/dashboard"), mp)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        java.util.List<Map<String, Object>> rows = JsonPath.read(body, "$.data.workload[?(@.userId=='" + lawyer.getId() + "')]");
        return rows.isEmpty() ? null : rows.get(0);
    }

    private String matterOf(String t) throws Exception { return createMatter(t, createClient(t, uniq(), "Load"), "Workload matter"); }

    private void task(String t, String matter, User assignee, int daysAgo) throws Exception {
        String id = read(mvc.perform(as(post("/api/v1/tasks"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'Work item','matterId':'%s','assigneeId':'%s'}".formatted(matter, assignee.getId())))).andExpect(status().isCreated()).andReturn(), "$.data.id");
        jdbc.update("update tasks set due_date = current_date - ? where id = ?::uuid", daysAgo, id);
    }

    private long number(Map<String, Object> row, String key) { return ((Number) row.get(key)).longValue(); }
    @Test
    void openAndOverdueTasksAreCountedPerLawyer() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        String m = matterOf(t);
        task(t, m, me, 4);
        task(t, m, me, 2);
        task(t, m, me, -3); // due in three days: open, not overdue
        Map<String, Object> r = row(me);
        Assertions.assertNotNull(r, "a lawyer with overdue tasks is listed first");
        Assertions.assertEquals(3, number(r, "openTasks"));
        Assertions.assertEquals(2, number(r, "overdueTasks"));
        Assertions.assertEquals(1, number(r, "leadMatters"));
    }
    @Test
    void comingHearingsOnTheLawyersMattersAreCounted() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        String m = matterOf(t);
        task(t, m, me, 1); // makes sure this lawyer sorts near the top
        for (int days : new int[] {3, 9, 40}) {
            mvc.perform(as(post("/api/v1/calendar/events"), t).contentType(MediaType.APPLICATION_JSON)
                    .content(json("{'eventType':'HEARING','title':'Hearing','matterId':'%s','startsAt':'%s'}".formatted(m, Instant.now().plus(days, ChronoUnit.DAYS))))).andExpect(status().isCreated());
        }
        mvc.perform(as(post("/api/v1/calendar/events"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'eventType':'MEETING','title':'Catch-up','matterId':'%s','startsAt':'%s'}".formatted(m, Instant.now().plus(2, ChronoUnit.DAYS))))).andExpect(status().isCreated());
        Map<String, Object> r = row(me);
        Assertions.assertNotNull(r);
        Assertions.assertEquals(2, number(r, "upcomingDeadlines"), "only hearings and deadlines in the next 14 days");
    }

    @Test
    void anotherLawyersTasksAreNotMine() throws Exception {
        User me = user("LAWYER");
        User other = user("LAWYER");
        String t = token(me);
        String m = matterOf(t);
        jdbc.update("insert into matter_assignments (matter_id, user_id, role) values (?::uuid, ?, 'SUPPORTING')", m, other.getId());
        task(t, m, other, 5);
        task(t, m, me, 1);
        Assertions.assertEquals(1, number(row(me), "openTasks"));
        Assertions.assertEquals(1, number(row(other), "openTasks"));
    }
}

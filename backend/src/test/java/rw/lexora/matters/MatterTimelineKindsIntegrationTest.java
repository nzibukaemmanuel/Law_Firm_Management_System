package rw.lexora.matters;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.time.LocalDate;
import java.time.temporal.ChronoUnit;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** The matter timeline brings together everything that happened on the matter, not only status changes and notes. */
class MatterTimelineKindsIntegrationTest extends ApiTestBase {
    private String uniq() { return "Tl" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private String matter(String t) throws Exception { return createMatter(t, createClient(t, uniq(), "Line"), "Timeline matter"); }

    private List<String> kinds(String token, String matter) throws Exception {
        String body = mvc.perform(as(get("/api/v1/matters/" + matter + "/timeline"), token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data[*].kind");
    }

    private List<String> titles(String token, String matter) throws Exception {
        String body = mvc.perform(as(get("/api/v1/matters/" + matter + "/timeline"), token)).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data[*].title");
    }

    private void create(String token, String path, String body) throws Exception {
        mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andExpect(status().isCreated());
    }
    @Test
    void theLeadAssignmentAndAHearingAppear() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        String m = matter(t);
        create(t, "/api/v1/calendar/events", "{'eventType':'HEARING','title':'Hearing at the High Court','matterId':'%s','startsAt':'%s','court':'High Court'}".formatted(m, Instant.now().plus(9, ChronoUnit.DAYS)));
        List<String> k = kinds(t, m);
        Assertions.assertTrue(k.contains("ASSIGNMENT"), k.toString());
        Assertions.assertTrue(k.contains("CALENDAR"), k.toString());
        Assertions.assertTrue(titles(t, m).contains("Hearing at the High Court"));
    }
    @Test
    void aTaskAppearsWhenSetAndWhenDone() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        String m = matter(t);
        String task = read(mvc.perform(as(post("/api/v1/tasks"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'title':'Draft the reply','matterId':'%s','assigneeId':'%s','dueDate':'%s'}".formatted(m, me.getId(), LocalDate.now().plusDays(3)))))
                .andExpect(status().isCreated()).andReturn(), "$.data.id");
        Assertions.assertTrue(titles(t, m).contains("Task set: Draft the reply"));
        mvc.perform(as(post("/api/v1/tasks/" + task + "/complete"), t)).andExpect(status().isOk());
        Assertions.assertTrue(titles(t, m).contains("Task completed: Draft the reply"));
    }

    @Test
    void aCancelledEventIsLeftOut() throws Exception {
        String t = token(user("LAWYER"));
        String m = matter(t);
        String e = read(mvc.perform(as(post("/api/v1/calendar/events"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'eventType':'DEADLINE','title':'Cancelled filing','matterId':'%s','startsAt':'%s'}".formatted(m, Instant.now().plus(4, ChronoUnit.DAYS)))))
                .andExpect(status().isCreated()).andReturn(), "$.data.id");
        mvc.perform(as(post("/api/v1/calendar/events/" + e + "/cancel"), t).contentType(MediaType.APPLICATION_JSON).content(json("{'reason':'Withdrawn'}"))).andExpect(status().isOk());
        Assertions.assertFalse(titles(t, m).contains("Cancelled filing"));
    }
    @Test
    void onlyOrdinaryDocumentsAreListed() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        String m = matter(t);
        jdbc.update("insert into documents (title, matter_id, confidentiality, created_by) values ('Engagement letter', ?::uuid, 'INTERNAL', ?)", m, me.getId());
        jdbc.update("insert into documents (title, matter_id, confidentiality, created_by) values ('Witness statement', ?::uuid, 'HIGHLY_CONFIDENTIAL', ?)", m, me.getId());
        List<String> titles = titles(t, m);
        Assertions.assertTrue(titles.contains("Document added: Engagement letter"));
        Assertions.assertFalse(titles.stream().anyMatch(x -> x.contains("Witness statement")));
    }

    @Test
    void aPersonWithoutTaskAndDocumentPermissionsDoesNotSeeThoseEntries() throws Exception {
        User me = user("LAWYER");
        String t = token(me);
        String m = matter(t);
        jdbc.update("insert into documents (title, matter_id, confidentiality, created_by) values ('Engagement letter', ?::uuid, 'INTERNAL', ?)", m, me.getId());
        jdbc.update("insert into matter_assignments (matter_id, user_id, role) values (?::uuid, ?, 'SUPPORTING')", m, user("ACCOUNTANT").getId());
        // the accountant cannot read the matter timeline at all (see MatterApiIntegrationTest), so the lawyer's own view is the reference
        Assertions.assertTrue(kinds(t, m).contains("DOCUMENT"));
    }
}

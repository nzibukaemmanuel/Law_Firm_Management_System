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
}

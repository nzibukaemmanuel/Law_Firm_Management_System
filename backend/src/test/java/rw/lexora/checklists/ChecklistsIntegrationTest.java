package rw.lexora.checklists;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.time.LocalDate;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import rw.lexora.support.ApiTestBase;

/** Checklists are managed by settings managers and applied to a matter by people who can write tasks on it. */
class ChecklistsIntegrationTest extends ApiTestBase {
    private String name() { return "Ck" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult send(String method, String token, String path, String body) throws Exception {
        var b = "PUT".equals(method) ? MockMvcRequestBuilders.put(path) : MockMvcRequestBuilders.post(path);
        return mvc.perform(as(b, token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private static final String STEPS = "[{'title':'Open the file','dueInDays':0,'priority':'HIGH'},{'title':'Send engagement letter','dueInDays':3},{'title':'Review at 30 days'}]";

    private String checklist(String admin) throws Exception {
        MvcResult r = send("POST", admin, "/api/v1/checklists", "{'name':'%s','items':%s}".formatted(name(), STEPS));
        Assertions.assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return read(r, "$.data.id");
    }

    @Test
    void onlySettingsManagersCreateChecklistsAndBadInputIsRefused() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String lawyer = token(user("LAWYER"));
        Assertions.assertEquals(403, send("POST", lawyer, "/api/v1/checklists", "{'name':'x','items':%s}".formatted(STEPS)).getResponse().getStatus());
        Assertions.assertEquals(400, send("POST", admin, "/api/v1/checklists", "{'name':'%s','items':[]}".formatted(name())).getResponse().getStatus());
        Assertions.assertEquals(400, send("POST", admin, "/api/v1/checklists", "{'name':'%s','items':[{'title':'A','priority':'SOON'}]}".formatted(name())).getResponse().getStatus());
        Assertions.assertEquals(400, send("POST", admin, "/api/v1/checklists", "{'name':'%s','items':[{'title':'A','dueInDays':-1}]}".formatted(name())).getResponse().getStatus());
        String n = name();
        Assertions.assertEquals(201, send("POST", admin, "/api/v1/checklists", "{'name':'%s','items':%s}".formatted(n, STEPS)).getResponse().getStatus());
        Assertions.assertEquals(409, send("POST", admin, "/api/v1/checklists", "{'name':'%s','items':%s}".formatted(n.toUpperCase(), STEPS)).getResponse().getStatus());
    }

    @Test
    void applyingMakesOneTaskPerStepForTheLeadWithDueDatesFromToday() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        var lead = user("LAWYER");
        String t = token(lead);
        String m = createMatter(t, createClient(t, name(), "Chk"), "Checklist matter");
        String ck = checklist(admin);
        MvcResult r = send("POST", t, "/api/v1/matters/" + m + "/checklists", "{'templateId':'%s'}".formatted(ck));
        Assertions.assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        Assertions.assertEquals(3, (int) com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.data.tasks"));
        Assertions.assertEquals(3, jdbc.queryForObject("select count(*) from tasks where matter_id = ?::uuid and assignee_id = ?", Integer.class, m, lead.getId()));
        Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from tasks where matter_id = ?::uuid and title = 'Send engagement letter' and due_date = ?",
                Integer.class, m, java.sql.Date.valueOf(LocalDate.now(java.time.ZoneId.of("Africa/Kigali")).plusDays(3))));
        Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from tasks where matter_id = ?::uuid and title = 'Open the file' and priority = 'HIGH'", Integer.class, m));
        Assertions.assertEquals(1, jdbc.queryForObject("select count(*) from tasks where matter_id = ?::uuid and title = 'Review at 30 days' and due_date is null", Integer.class, m));
    }

    @Test
    void applyingTheSameChecklistTwiceNeedsConfirmationAndRunsAreListed() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String t = token(user("LAWYER"));
        String m = createMatter(t, createClient(t, name(), "Chk"), "Twice");
        String ck = checklist(admin);
        Assertions.assertEquals(201, send("POST", t, "/api/v1/matters/" + m + "/checklists", "{'templateId':'%s'}".formatted(ck)).getResponse().getStatus());
        MvcResult dup = send("POST", t, "/api/v1/matters/" + m + "/checklists", "{'templateId':'%s'}".formatted(ck));
        Assertions.assertEquals(409, dup.getResponse().getStatus());
        Assertions.assertTrue(dup.getResponse().getContentAsString().contains("ALREADY_APPLIED"));
        Assertions.assertEquals(6 - 3, jdbc.queryForObject("select count(*) from tasks where matter_id = ?::uuid", Integer.class, m), "the refused attempt made nothing");
        Assertions.assertEquals(201, send("POST", t, "/api/v1/matters/" + m + "/checklists", "{'templateId':'%s','again':true}".formatted(ck)).getResponse().getStatus());
        Assertions.assertEquals(6, jdbc.queryForObject("select count(*) from tasks where matter_id = ?::uuid", Integer.class, m));
        mvc.perform(as(get("/api/v1/matters/" + m + "/checklists"), t)).andExpect(status().isOk()).andExpect(jsonPath("$.data.length()").value(2))
                .andExpect(jsonPath("$.data[0].taskCount").value(3));
    }

    @Test
    void aSwitchedOffChecklistCannotBeAppliedAndAccessRulesHold() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String owner = token(user("LAWYER"));
        String other = token(user("LAWYER"));
        String m = createMatter(owner, createClient(owner, name(), "Chk"), "Private");
        String n = name();
        String off = read(send("POST", admin, "/api/v1/checklists", "{'name':'%s','active':false,'items':%s}".formatted(n, STEPS)), "$.data.id");
        Assertions.assertFalse(mvc.perform(as(get("/api/v1/checklists"), owner)).andReturn().getResponse().getContentAsString().contains(n));
        Assertions.assertTrue(mvc.perform(as(get("/api/v1/checklists/manage"), admin)).andReturn().getResponse().getContentAsString().contains(n));
        Assertions.assertEquals(409, send("POST", owner, "/api/v1/matters/" + m + "/checklists", "{'templateId':'%s'}".formatted(off)).getResponse().getStatus());
        String on = checklist(admin);
        Assertions.assertEquals(404, send("POST", other, "/api/v1/matters/" + m + "/checklists", "{'templateId':'%s'}".formatted(on)).getResponse().getStatus());
        Assertions.assertEquals(403, send("POST", token(user("RECEPTIONIST")), "/api/v1/matters/" + m + "/checklists", "{'templateId':'%s'}".formatted(on)).getResponse().getStatus());
    }

    @Test
    void editingReplacesTheStepsInOrder() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String ck = checklist(admin);
        MvcResult r = send("PUT", admin, "/api/v1/checklists/" + ck, "{'name':'%s','items':[{'title':'Only step','dueInDays':7,'priority':'low'}]}".formatted(name()));
        Assertions.assertEquals(200, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        Assertions.assertEquals(1, (int) com.jayway.jsonpath.JsonPath.read(r.getResponse().getContentAsString(), "$.data.items.length()"));
        Assertions.assertEquals("LOW", read(r, "$.data.items[0].priority"));
    }
}

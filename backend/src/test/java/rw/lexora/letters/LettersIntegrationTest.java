package rw.lexora.letters;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockMvcRequestBuilders;
import rw.lexora.support.ApiTestBase;

/** Letter templates are managed by settings managers and filled from a matter by people who write documents. */
class LettersIntegrationTest extends ApiTestBase {
    private String name() { return "Lt" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private MvcResult send(String method, String token, String path, String body) throws Exception {
        var b = "PUT".equals(method) ? MockMvcRequestBuilders.put(path) : MockMvcRequestBuilders.post(path);
        return mvc.perform(as(b, token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    private String template(String admin, String body) throws Exception {
        MvcResult r = send("POST", admin, "/api/v1/letter-templates", "{'name':'%s','description':'d','body':'%s'}".formatted(name(), body));
        Assertions.assertEquals(201, r.getResponse().getStatus(), r.getResponse().getContentAsString());
        return read(r, "$.data.id");
    }

    @Test
    void onlySettingsManagersCreateTemplatesAndUnknownPlaceholdersAreRefused() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String lawyer = token(user("LAWYER"));
        Assertions.assertEquals(403, send("POST", lawyer, "/api/v1/letter-templates", "{'name':'x','body':'Hello'}").getResponse().getStatus());
        MvcResult bad = send("POST", admin, "/api/v1/letter-templates", "{'name':'%s','body':'Dear {{client.nane}}'}".formatted(name()));
        Assertions.assertEquals(400, bad.getResponse().getStatus());
        Assertions.assertEquals("UNKNOWN_PLACEHOLDER", read(bad, "$.error.code"));
        Assertions.assertTrue(bad.getResponse().getContentAsString().contains("{{client.nane}}"));
        String id = template(admin, "Dear {{client.name}},");
        MvcResult dup = send("POST", admin, "/api/v1/letter-templates", "{'name':'x','body':'Hi'}");
        Assertions.assertEquals(201, dup.getResponse().getStatus());
        Assertions.assertEquals(409, send("POST", admin, "/api/v1/letter-templates", "{'name':'X','body':'Hi'}").getResponse().getStatus());
        Assertions.assertEquals(200, send("PUT", admin, "/api/v1/letter-templates/" + id, "{'name':'%s','body':'Dear {{client.name}}, new'}".formatted(name())).getResponse().getStatus());
    }

    @Test
    void aSwitchedOffTemplateIsHiddenFromWritersButStillManaged() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String lawyer = token(user("LAWYER"));
        String n = name();
        MvcResult r = send("POST", admin, "/api/v1/letter-templates", "{'name':'%s','body':'Hello','active':false}".formatted(n));
        Assertions.assertEquals(201, r.getResponse().getStatus());
        Assertions.assertFalse(mvc.perform(as(get("/api/v1/letter-templates"), lawyer)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString().contains(n));
        Assertions.assertTrue(mvc.perform(as(get("/api/v1/letter-templates/manage"), admin)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString().contains(n));
        mvc.perform(as(get("/api/v1/letter-templates/manage"), lawyer)).andExpect(status().isForbidden());
        String m = createMatter(lawyer, createClient(lawyer, name(), "Off"), "Off matter");
        String off = read(r, "$.data.id");
        Assertions.assertEquals(409, send("POST", lawyer, "/api/v1/matters/" + m + "/letters/preview", "{'templateId':'%s'}".formatted(off)).getResponse().getStatus());
    }

    @Test
    void previewFillsTheMatterDetailsAndTheLetterIsSavedAsAPdfOnTheMatter() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String lawyer = token(user("LAWYER"));
        String first = name();
        String client = createClient(lawyer, first, "Letterco");
        String m = createMatter(lawyer, client, "Boundary dispute");
        String tpl = template(admin, "Dear {{client.name}},\\n\\nRe: {{matter.title}} ({{matter.reference}}).\\n\\nYours, {{lead.name}} - {{today}} - {{matter.caseNumber}}");
        MvcResult p = send("POST", lawyer, "/api/v1/matters/" + m + "/letters/preview", "{'templateId':'%s'}".formatted(tpl));
        Assertions.assertEquals(200, p.getResponse().getStatus(), p.getResponse().getContentAsString());
        String text = read(p, "$.data.text");
        Assertions.assertTrue(text.contains("Dear " + first + " Letterco,"), text);
        Assertions.assertTrue(text.contains("Boundary dispute"), text);
        Assertions.assertFalse(text.contains("{{"), text);
        Assertions.assertTrue(p.getResponse().getContentAsString().contains("matter.caseNumber"), "an empty value is reported as missing");
        MvcResult g = send("POST", lawyer, "/api/v1/matters/" + m + "/letters", "{'templateId':'%s','title':'Letter of engagement'}".formatted(tpl));
        Assertions.assertEquals(201, g.getResponse().getStatus(), g.getResponse().getContentAsString());
        String doc = read(g, "$.data.id");
        byte[] bytes = mvc.perform(as(get("/api/v1/documents/" + doc + "/download"), lawyer)).andExpect(status().isOk()).andReturn().getResponse().getContentAsByteArray();
        Assertions.assertEquals("%PDF", new String(bytes, 0, 4));
        mvc.perform(as(get("/api/v1/documents?matterId=" + m), lawyer)).andExpect(jsonPath("$.data.items[0].title").value("Letter of engagement"));
    }

    @Test
    void aLawyerWithoutAccessToTheMatterCannotWriteALetterOnIt() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String owner = token(user("LAWYER"));
        String other = token(user("LAWYER"));
        String m = createMatter(owner, createClient(owner, name(), "Hidden"), "Private");
        String tpl = template(admin, "Hello {{client.name}}");
        Assertions.assertEquals(404, send("POST", other, "/api/v1/matters/" + m + "/letters/preview", "{'templateId':'%s'}".formatted(tpl)).getResponse().getStatus());
        Assertions.assertEquals(404, send("POST", other, "/api/v1/matters/" + m + "/letters", "{'templateId':'%s'}".formatted(tpl)).getResponse().getStatus());
        Assertions.assertEquals(403, send("POST", token(user("RECEPTIONIST")), "/api/v1/matters/" + m + "/letters", "{'templateId':'%s'}".formatted(tpl)).getResponse().getStatus());
    }
}

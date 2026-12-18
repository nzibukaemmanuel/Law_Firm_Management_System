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
        Assertions.assertEquals(409, send("POST", lawyer, "/api/v1/matters/" + m + "/letters/preview", "{'templateId':'%s'}".formatted(read(r, "$.data.id"))).getResponse().getStatus());
    }
}

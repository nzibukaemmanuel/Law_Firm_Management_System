package rw.lexora.search;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.support.ApiTestBase;

/** One search box over everything the caller may read, and nothing they may not. */
class SearchApiIntegrationTest extends ApiTestBase {
    private String word() { return "Zq" + UUID.randomUUID().toString().replace("-", "").substring(0, 12); }

    private List<String> types(String token, String q) throws Exception {
        String body = mvc.perform(as(get("/api/v1/search?q=" + q), token)).andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
        return JsonPath.read(body, "$.data.groups[*].type");
    }

    private MvcResult postJson(String token, String path, String body) throws Exception {
        return mvc.perform(as(post(path), token).contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }
}

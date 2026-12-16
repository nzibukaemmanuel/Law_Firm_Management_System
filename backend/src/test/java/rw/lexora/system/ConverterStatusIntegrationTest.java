package rw.lexora.system;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;

import org.junit.jupiter.api.Test;
import rw.lexora.support.ApiTestBase;

class ConverterStatusIntegrationTest extends ApiTestBase {
    @Test
    void statusListsTheOfficePreviewConverterAndItDoesNotMakeTheSystemLookBroken() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        mvc.perform(as(get("/api/v1/admin/status"), admin))
                .andExpect(jsonPath("$.data.checks[?(@.key=='converter')].name").value(org.hamcrest.Matchers.contains("Office preview")))
                // not set up in tests: "off", which never counts as a problem
                .andExpect(jsonPath("$.data.checks[?(@.key=='converter')].state").value(org.hamcrest.Matchers.contains("OFF")));
    }
}

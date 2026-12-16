package rw.lexora.notification;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.support.ApiTestBase;

/** An administrator can see the email setup and send a test message; nobody else can. */
class EmailAdminIntegrationTest extends ApiTestBase {
    @Test
    void onlyAnAdministratorCanCheckEmailAndAnInvalidAddressIsRefused() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        String lawyer = token(user("LAWYER"));
        mvc.perform(as(get("/api/v1/admin/email"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/admin/email"), admin)).andExpect(status().isOk()).andExpect(jsonPath("$.data.mode").exists());
        mvc.perform(as(post("/api/v1/admin/email/test"), lawyer).contentType(MediaType.APPLICATION_JSON).content(json("{'to':'a@b.rw'}")))
                .andExpect(status().isForbidden());
        mvc.perform(as(post("/api/v1/admin/email/test"), admin).contentType(MediaType.APPLICATION_JSON).content(json("{'to':'not-an-email'}")))
                .andExpect(status().isBadRequest());
        mvc.perform(as(post("/api/v1/admin/email/test"), admin).contentType(MediaType.APPLICATION_JSON).content(json("{'to':'owner@firm.rw'}")))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.delivered").value(true));
    }
}

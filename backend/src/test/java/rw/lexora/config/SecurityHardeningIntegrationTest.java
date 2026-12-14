package rw.lexora.config;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import rw.lexora.support.ApiTestBase;

class SecurityHardeningIntegrationTest extends ApiTestBase {
    @Test
    void apiResponsesCarrySecurityHeadersAndAreNotCacheable() throws Exception {
        String t = token(user("LAWYER"));
        mvc.perform(as(get("/api/v1/clients"), t)).andExpect(status().isOk())
                .andExpect(header().string("X-Content-Type-Options", "nosniff"))
                .andExpect(header().string("X-Frame-Options", "DENY"))
                .andExpect(header().string("Content-Security-Policy", org.hamcrest.Matchers.containsString("default-src 'none'")))
                .andExpect(header().string("Referrer-Policy", "no-referrer"))
                .andExpect(header().string("Permissions-Policy", org.hamcrest.Matchers.containsString("camera=()")))
                .andExpect(header().string("Cache-Control", org.hamcrest.Matchers.containsString("no-store")));
    }

    @Test
    void errorsDoNotLeakInternals() throws Exception {
        String t = token(user("LAWYER"));
        String body = mvc.perform(as(get("/api/v1/clients/00000000-0000-0000-0000-000000000000"), t)).andExpect(status().isNotFound())
                .andReturn().getResponse().getContentAsString();
        org.junit.jupiter.api.Assertions.assertFalse(body.contains("Exception") || body.contains("at rw.lexora") || body.contains("SQL"), body);
        mvc.perform(as(post("/api/v1/clients"), t).contentType(MediaType.APPLICATION_JSON).content("{broken"))
                .andExpect(status().isBadRequest());
    }

    @Test
    void unauthenticatedAndTamperedTokensAreRejectedEverywhere() throws Exception {
        for (String path : new String[] {"/api/v1/clients", "/api/v1/matters", "/api/v1/billing/invoices", "/api/v1/reports/finance",
                "/api/v1/portal/matters", "/api/v1/notifications", "/api/v1/dashboard", "/api/v1/privacy/data-requests"}) {
            mvc.perform(get(path)).andExpect(status().isUnauthorized());
            mvc.perform(get(path).header("Authorization", "Bearer not.a.token")).andExpect(status().isUnauthorized());
        }
        String t = token(user("LAWYER"));
        mvc.perform(get("/api/v1/clients").header("Authorization", "Bearer " + t.substring(0, t.length() - 3) + "abc"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void unknownPathsAndWrongMethodsAreClientErrorsNotServerErrors() throws Exception {
        String t = token(user("LAWYER"));
        mvc.perform(as(get("/api/v1/no-such-thing"), t)).andExpect(status().isNotFound());
        mvc.perform(as(delete("/api/v1/dashboard"), t)).andExpect(status().isMethodNotAllowed());
        mvc.perform(as(post("/api/v1/clients"), t).contentType(MediaType.TEXT_PLAIN).content("x")).andExpect(status().isUnsupportedMediaType());
    }

    @Test
    void corsAllowsOnlyTheConfiguredOrigin() throws Exception {
        mvc.perform(options("/api/v1/clients").header("Origin", "https://evil.example").header("Access-Control-Request-Method", "GET"))
                .andExpect(status().isForbidden());
    }

    @Test
    void healthIsPublicButDetailsAreNot() throws Exception {
        mvc.perform(get("/actuator/health")).andExpect(status().isOk());
        mvc.perform(get("/actuator/env")).andExpect(status().is4xxClientError());
    }
}

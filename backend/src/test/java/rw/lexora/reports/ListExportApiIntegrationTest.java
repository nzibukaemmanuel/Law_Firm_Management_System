package rw.lexora.reports;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import rw.lexora.support.ApiTestBase;

class ListExportApiIntegrationTest extends ApiTestBase {
    private String name() { return "Ex" + UUID.randomUUID().toString().replace("-", "").substring(0, 10); }

    private String csv(String token, String path, String... params) throws Exception {
        var req = get(path);
        for (int i = 0; i < params.length; i += 2) req = req.param(params[i], params[i + 1]);
        var res = mvc.perform(as(req, token)).andExpect(status().isOk()).andReturn().getResponse();
        Assertions.assertTrue(res.getContentType().startsWith("text/csv"));
        return res.getContentAsString(java.nio.charset.StandardCharsets.UTF_8);
    }

    @Test
    void clientsCsvHonoursTheSearchAndIsRecordedWithoutContent() throws Exception {
        String lawyer = token(user("LAWYER"));
        String n = name();
        createClient(lawyer, n, "Export");
        createClient(lawyer, name(), "Other");
        String out = csv(lawyer, "/api/v1/exports/clients.csv", "q", n);
        Assertions.assertTrue(out.startsWith("﻿\"Reference\",\"Name\""));
        Assertions.assertTrue(out.contains(n));
        Assertions.assertEquals(2, out.trim().split("\r\n").length);
        String details = jdbc.queryForObject("select details::text from audit_log where action = 'LIST_EXPORTED' and entity_type = 'CLIENT' order by id desc limit 1", String.class);
        Assertions.assertFalse(details.contains(n));
        Assertions.assertTrue(details.contains("\"rows\""));
    }

    @Test
    void mattersCsvOnlyHasMattersTheLawyerMayOpen() throws Exception {
        String a = token(user("LAWYER"));
        String b = token(user("LAWYER"));
        String mine = "Mine" + name();
        String theirs = "Theirs" + name();
        createMatter(a, createClient(a, name(), "M"), mine);
        createMatter(b, createClient(b, name(), "M"), theirs);
        String out = csv(a, "/api/v1/exports/matters.csv");
        Assertions.assertTrue(out.contains(mine));
        Assertions.assertFalse(out.contains(theirs));
        Assertions.assertTrue(csv(token(user("MANAGING_PARTNER")), "/api/v1/exports/matters.csv", "q", theirs).contains(theirs));
    }

    @Test
    void formulaLookingNamesAreDefused() throws Exception {
        String lawyer = token(user("LAWYER"));
        String n = "=cmd" + name();
        createClient(lawyer, n, "Formula");
        String out = csv(lawyer, "/api/v1/exports/clients.csv", "q", n.substring(1));
        Assertions.assertTrue(out.contains("\"'=cmd"));
    }

    @Test
    void invoicesCsvNeedsBillingAccess() throws Exception {
        String acc = token(user("ACCOUNTANT"));
        Assertions.assertTrue(csv(acc, "/api/v1/exports/invoices.csv").startsWith("﻿\"Invoice\",\"Client\""));
        mvc.perform(as(get("/api/v1/exports/invoices.csv"), token(user("RECEPTIONIST")))).andExpect(status().isForbidden());
    }

    @Test
    void everyListAlsoComesAsAPdf() throws Exception {
        String lawyer = token(user("LAWYER"));
        String n = name();
        createClient(lawyer, n, "Pdf");
        for (String path : new String[] {"clients", "matters"}) {
            var res = mvc.perform(as(get("/api/v1/exports/" + path + ".pdf"), lawyer)).andExpect(status().isOk()).andReturn().getResponse();
            Assertions.assertEquals("application/pdf", res.getContentType());
            Assertions.assertTrue(new String(res.getContentAsByteArray(), 0, 4, java.nio.charset.StandardCharsets.US_ASCII).equals("%PDF"));
            Assertions.assertTrue(res.getHeader("Content-Disposition").contains(path + ".pdf"));
        }
        mvc.perform(as(get("/api/v1/exports/invoices.pdf"), token(user("ACCOUNTANT")))).andExpect(status().isOk());
        mvc.perform(as(get("/api/v1/exports/invoices.pdf"), token(user("RECEPTIONIST")))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/exports/clients.pdf")).andExpect(status().isUnauthorized());
        String details = jdbc.queryForObject("select details::text from audit_log where action = 'LIST_EXPORTED' and entity_type = 'CLIENT' order by id desc limit 1", String.class);
        Assertions.assertTrue(details.contains("pdf"));
        Assertions.assertFalse(details.contains(n));
    }

    @Test
    void permissionsAndBadFiltersAreEnforced() throws Exception {
        mvc.perform(get("/api/v1/exports/clients.csv")).andExpect(status().isUnauthorized());
        mvc.perform(as(get("/api/v1/exports/clients.csv"), token(user("ACCOUNTANT")))).andExpect(status().isOk()); // holds CLIENT_READ
        mvc.perform(as(get("/api/v1/exports/clients.csv").param("type", "NOPE"), token(user("LAWYER")))).andExpect(status().isBadRequest());
    }
}

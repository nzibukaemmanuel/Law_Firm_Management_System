package rw.lexora.trust;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import rw.lexora.support.ApiTestBase;

class TrustExportApiIntegrationTest extends ApiTestBase {
    private static boolean isPdf(byte[] b) { return b.length > 4 && b[0] == '%' && b[1] == 'P' && b[2] == 'D' && b[3] == 'F'; }

    @Test
    void trustRecordsComeAsPdfForPeopleWhoMayReadTrust() throws Exception {
        String acc = token(user("ACCOUNTANT"));
        for (String path : new String[] {"/api/v1/trust/accounts.pdf", "/api/v1/trust/reconciliations.pdf", "/api/v1/trust/accounts/" + UUID.randomUUID() + "/ledger.pdf"}) {
            var res = mvc.perform(as(get(path), acc)).andExpect(status().isOk()).andReturn().getResponse();
            Assertions.assertEquals("application/pdf", res.getContentType());
            Assertions.assertTrue(isPdf(res.getContentAsByteArray()), path);
        }
        Integer audited = jdbc.queryForObject("select count(*) from audit_log where action = 'TRUST_REPORT_EXPORTED'", Integer.class);
        Assertions.assertTrue(audited != null && audited >= 3);
    }

    @Test
    void othersAreRefused() throws Exception {
        mvc.perform(get("/api/v1/trust/accounts.pdf")).andExpect(status().isUnauthorized());
        mvc.perform(as(get("/api/v1/trust/accounts.pdf"), token(user("RECEPTIONIST")))).andExpect(status().isForbidden());
        mvc.perform(as(get("/api/v1/trust/reconciliations.pdf"), token(user("LAWYER")))).andExpect(status().isForbidden());
    }
}

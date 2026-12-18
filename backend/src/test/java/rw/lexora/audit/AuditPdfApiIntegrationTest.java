package rw.lexora.audit;

import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import java.util.UUID;
import org.junit.jupiter.api.Assertions;
import org.junit.jupiter.api.Test;
import rw.lexora.support.ApiTestBase;

class AuditPdfApiIntegrationTest extends ApiTestBase {
    @Test
    void auditTrailComesAsPdfForAuditReadersOnly() throws Exception {
        String id = "Ap" + UUID.randomUUID().toString().replace("-", "").substring(0, 10);
        jdbc.update("insert into audit_log (actor_email, action, entity_type, entity_id, outcome) values ('probe@example.test', 'PROBE_PDF', 'PROBE', ?, 'SUCCESS')", id);
        var res = mvc.perform(as(get("/api/v1/audit/export.pdf").param("entityId", id), token(user("ADMINISTRATOR")))).andExpect(status().isOk()).andReturn().getResponse();
        byte[] b = res.getContentAsByteArray();
        Assertions.assertEquals("application/pdf", res.getContentType());
        Assertions.assertEquals("%PDF", new String(b, 0, 4, java.nio.charset.StandardCharsets.US_ASCII));
        mvc.perform(as(get("/api/v1/audit/export.pdf"), token(user("LAWYER")))).andExpect(status().isForbidden());
        mvc.perform(get("/api/v1/audit/export.pdf")).andExpect(status().isUnauthorized());
    }
}

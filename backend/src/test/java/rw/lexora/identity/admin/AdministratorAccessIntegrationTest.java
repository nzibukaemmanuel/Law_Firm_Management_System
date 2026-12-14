package rw.lexora.identity.admin;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

import org.junit.jupiter.api.Test;
import rw.lexora.support.ApiTestBase;

/** The Administrator role can open every area of the system. */
class AdministratorAccessIntegrationTest extends ApiTestBase {
    @Test
    void administratorHoldsEveryPermissionExceptClientPortalAccess() {
        Long missing = jdbc.queryForObject("""
                select count(*) from permissions p where p.code <> 'PORTAL_ACCESS' and not exists (
                  select 1 from role_permissions rp join roles r on r.id = rp.role_id
                  where r.code = 'ADMINISTRATOR' and rp.permission_id = p.id)""", Long.class);
        assertThat(missing).isZero();
        Long portal = jdbc.queryForObject("""
                select count(*) from role_permissions rp join roles r on r.id = rp.role_id
                join permissions p on p.id = rp.permission_id where r.code = 'ADMINISTRATOR' and p.code = 'PORTAL_ACCESS'""", Long.class);
        assertThat(portal).isZero();
    }

    @Test
    void administratorCanOpenEveryAreaOfTheSystem() throws Exception {
        String admin = token(user("ADMINISTRATOR"));
        for (String path : new String[] {"/api/v1/clients", "/api/v1/matters", "/api/v1/documents", "/api/v1/users",
                "/api/v1/roles", "/api/v1/leave/requests", "/api/v1/privacy/data-requests", "/api/v1/document-quarantine",
                "/api/v1/auth/me"}) {
            mvc.perform(as(get(path), admin)).andExpect(status().isOk());
        }
    }
}

package rw.lexora.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.http.MediaType;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.identity.security.TotpService;
import rw.lexora.support.ApiTestBase;

/** Administrators and managing partners must set up MFA before they can do anything else. */
@TestPropertySource(properties = "lexora.security.mfa-enforced=true")
class MfaEnforcementIntegrationTest extends ApiTestBase {
    @Autowired TotpService totp;

    private MvcResult login(User u, String code) throws Exception {
        String body = code == null ? "{'email':'%s','password':'%s'}".formatted(u.getEmail(), PW)
                : "{'email':'%s','password':'%s','mfaCode':'%s'}".formatted(u.getEmail(), PW, code);
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    @Test
    void privilegedUserWithoutMfaCanOnlySetItUp() throws Exception {
        for (String role : new String[] {"ADMINISTRATOR", "MANAGING_PARTNER"}) {
            User u = user(role);
            MvcResult r = login(u, null);
            assertThat(r.getResponse().getStatus()).isEqualTo(200);
            assertThat((Boolean) JsonPath.read(r.getResponse().getContentAsString(), "$.data.user.mfaSetupRequired")).isTrue();
            assertThat((List<?>) JsonPath.read(r.getResponse().getContentAsString(), "$.data.user.permissions")).isEmpty();
            String t = JsonPath.read(r.getResponse().getContentAsString(), "$.data.accessToken");

            mvc.perform(as(get("/api/v1/users"), t)).andExpect(status().isForbidden())
                    .andExpect(jsonPath("$.error.code").value("MFA_ENROLMENT_REQUIRED"));
            mvc.perform(as(get("/api/v1/matter-categories"), t)).andExpect(status().isForbidden());
            mvc.perform(as(get("/api/v1/auth/me"), t)).andExpect(status().isOk());
        }
    }

    @Test
    void otherRolesAreNotForcedToUseMfa() throws Exception {
        String t = token(user("LAWYER"));
        mvc.perform(as(get("/api/v1/clients"), t)).andExpect(status().isOk());
    }

    @Test
    void enablingMfaUnlocksTheSessionAndGivesRecoveryCodesThatWorkOnce() throws Exception {
        User admin = user("ADMINISTRATOR");
        String t = token(admin);
        MvcResult setup = mvc.perform(as(post("/api/v1/auth/mfa/setup"), t)).andExpect(status().isOk()).andReturn();
        String secret = JsonPath.read(setup.getResponse().getContentAsString(), "$.data.secret");
        MvcResult enabled = mvc.perform(as(post("/api/v1/auth/mfa/enable"), t).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'code':'" + totp.codeAt(secret, Instant.now()) + "'}"))).andExpect(status().isOk()).andReturn();
        List<String> codes = JsonPath.read(enabled.getResponse().getContentAsString(), "$.data.recoveryCodes");
        assertThat(codes).hasSize(8).doesNotHaveDuplicates();

        // Same token, now allowed.
        mvc.perform(as(get("/api/v1/users"), t)).andExpect(status().isOk());

        // The stored codes are hashes, not the codes.
        Integer plain = jdbc.queryForObject("select count(*) from mfa_recovery_codes where code_hash = ?", Integer.class, codes.get(0));
        assertThat(plain).isZero();

        assertThat(login(admin, null).getResponse().getStatus()).isEqualTo(401);
        assertThat(login(admin, codes.get(0)).getResponse().getStatus()).isEqualTo(200);
        assertThat(login(admin, codes.get(0)).getResponse().getStatus()).isEqualTo(401); // used up
        assertThat(login(admin, codes.get(1).toLowerCase().replace("-", "")).getResponse().getStatus()).isEqualTo(200);
        assertThat(login(admin, "AAAAA-AAAAA").getResponse().getStatus()).isEqualTo(401);
        Integer audited = jdbc.queryForObject("select count(*) from audit_log where action = 'MFA_RECOVERY_CODE_USED' and actor_email = ?",
                Integer.class, admin.getEmail());
        assertThat(audited).isEqualTo(2);
    }

    @Test
    void resettingMfaRemovesRecoveryCodesAndRequiresEnrolmentAgain() throws Exception {
        User victim = user("MANAGING_PARTNER");
        String vt = token(victim);
        MvcResult setup = mvc.perform(as(post("/api/v1/auth/mfa/setup"), vt)).andReturn();
        String secret = JsonPath.read(setup.getResponse().getContentAsString(), "$.data.secret");
        mvc.perform(as(post("/api/v1/auth/mfa/enable"), vt).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'code':'" + totp.codeAt(secret, Instant.now()) + "'}"))).andExpect(status().isOk());

        User admin = user("ADMINISTRATOR");
        String at = token(admin);
        String secret2 = JsonPath.read(mvc.perform(as(post("/api/v1/auth/mfa/setup"), at)).andReturn().getResponse().getContentAsString(), "$.data.secret");
        mvc.perform(as(post("/api/v1/auth/mfa/enable"), at).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'code':'" + totp.codeAt(secret2, Instant.now()) + "'}"))).andExpect(status().isOk());

        mvc.perform(as(post("/api/v1/users/" + victim.getId() + "/mfa/reset"), at)).andExpect(status().isNoContent());
        Integer left = jdbc.queryForObject("select count(*) from mfa_recovery_codes where user_id = ?", Integer.class, victim.getId());
        assertThat(left).isZero();
        MvcResult again = login(victim, null);
        assertThat(again.getResponse().getStatus()).isEqualTo(200);
        assertThat((Boolean) JsonPath.read(again.getResponse().getContentAsString(), "$.data.user.mfaSetupRequired")).isTrue();
    }
}

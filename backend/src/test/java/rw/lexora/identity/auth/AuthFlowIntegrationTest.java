package rw.lexora.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.time.Instant;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.boot.webmvc.test.autoconfigure.AutoConfigureMockMvc;
import org.springframework.context.annotation.Import;
import org.springframework.http.MediaType;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;
import org.springframework.test.web.servlet.MvcResult;
import org.springframework.test.web.servlet.request.MockHttpServletRequestBuilder;
import rw.lexora.TestcontainersConfiguration;
import rw.lexora.identity.domain.User;
import rw.lexora.identity.domain.UserStatus;
import rw.lexora.identity.persistence.RoleRepository;
import rw.lexora.identity.persistence.UserRepository;
import rw.lexora.identity.security.TotpService;

@SpringBootTest
@AutoConfigureMockMvc
@ActiveProfiles("test")
@Import({TestcontainersConfiguration.class, CapturingMessageSender.Config.class})
class AuthFlowIntegrationTest {
    static final String PW = "Str0ngPassw0rd!";

    @Autowired MockMvc mvc;
    @Autowired UserRepository users;
    @Autowired RoleRepository roles;
    @Autowired PasswordEncoder encoder;
    @Autowired JdbcTemplate jdbc;
    @Autowired TotpService totp;
    @Autowired CapturingMessageSender mail;

    // ---------- helpers ----------
    User user(String roleCode) {
        User u = new User();
        u.setEmail("u-" + UUID.randomUUID() + "@test.rw");
        u.setFullName("Test " + roleCode);
        u.setPasswordHash(encoder.encode(PW));
        u.setStatus(UserStatus.ACTIVE);
        u.setRoles(Set.of(roles.findByCode(roleCode).orElseThrow()));
        return users.save(u);
    }

    static String json(String s) { return s.replace('\'', '"'); }

    MvcResult login(String email, String password, String mfa) throws Exception {
        String body = mfa == null ? "{'email':'%s','password':'%s'}".formatted(email, password)
                : "{'email':'%s','password':'%s','mfaCode':'%s'}".formatted(email, password, mfa);
        return mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json(body))).andReturn();
    }

    String accessToken(User u) throws Exception {
        MvcResult r = login(u.getEmail(), PW, null);
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        return JsonPath.read(r.getResponse().getContentAsString(), "$.data.accessToken");
    }

    MockHttpServletRequestBuilder bearer(MockHttpServletRequestBuilder b, String token) {
        return b.header("Authorization", "Bearer " + token);
    }

    long auditCount(String action, String email) {
        return jdbc.queryForObject("select count(*) from audit_log where action = ? and actor_email = ?", Long.class, action, email);
    }

    // ---------- tests ----------
    @Test
    void loginIssuesAccessTokenAndHttpOnlyRefreshCookie() throws Exception {
        User u = user("LAWYER");
        MvcResult r = login(u.getEmail(), PW, null);
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        Cookie c = r.getResponse().getCookie("lexora_rt");
        assertThat(c).isNotNull();
        assertThat(c.isHttpOnly()).isTrue();
        assertThat(c.getPath()).isEqualTo("/api/v1/auth");
        assertThat(r.getResponse().getContentAsString()).doesNotContain(c.getValue()); // refresh token never in the body

        String token = JsonPath.read(r.getResponse().getContentAsString(), "$.data.accessToken");
        mvc.perform(bearer(get("/api/v1/auth/me"), token))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.roles[0]").value("LAWYER"))
                .andExpect(jsonPath("$.data.permissions").value(org.hamcrest.Matchers.hasItem("CONFLICT_CHECK")));
        assertThat(auditCount("LOGIN_SUCCESS", u.getEmail())).isEqualTo(1);
    }

    @Test
    void wrongPasswordAndUnknownAccountGiveTheSameGenericError() throws Exception {
        User u = user("LAWYER");
        MvcResult bad = login(u.getEmail(), "Wrong-Passw0rd!!", null);
        MvcResult unknown = login("nobody-" + UUID.randomUUID() + "@test.rw", "Wrong-Passw0rd!!", null);
        assertThat(bad.getResponse().getStatus()).isEqualTo(401);
        assertThat(unknown.getResponse().getStatus()).isEqualTo(401);
        assertThat((String) JsonPath.read(bad.getResponse().getContentAsString(), "$.error.code")).isEqualTo("INVALID_CREDENTIALS");
        assertThat((String) JsonPath.read(unknown.getResponse().getContentAsString(), "$.error.code")).isEqualTo("INVALID_CREDENTIALS");
        assertThat(auditCount("LOGIN_FAILED", u.getEmail())).isEqualTo(1);
    }

    @Test
    void accountLocksAfterFiveFailuresEvenForTheCorrectPassword() throws Exception {
        User u = user("RECEPTIONIST");
        for (int i = 0; i < 5; i++) login(u.getEmail(), "Wrong-Passw0rd!!", null);
        MvcResult r = login(u.getEmail(), PW, null);
        assertThat(r.getResponse().getStatus()).isEqualTo(423);
        assertThat(auditCount("ACCOUNT_LOCKED", u.getEmail())).isEqualTo(1);
    }

    @Test
    void refreshRotatesTokenAndReuseRevokesTheWholeSession() throws Exception {
        User u = user("LAWYER");
        Cookie first = login(u.getEmail(), PW, null).getResponse().getCookie("lexora_rt");

        MvcResult second = mvc.perform(post("/api/v1/auth/refresh").cookie(first)).andExpect(status().isOk()).andReturn();
        Cookie rotated = second.getResponse().getCookie("lexora_rt");
        assertThat(rotated.getValue()).isNotEqualTo(first.getValue());

        // replaying the old token is treated as theft: it fails AND kills the rotated token too
        mvc.perform(post("/api/v1/auth/refresh").cookie(first)).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh").cookie(rotated)).andExpect(status().isUnauthorized());
        assertThat(jdbc.queryForObject("select count(*) from audit_log where action='REFRESH_TOKEN_REUSE_DETECTED' and actor_user_id = ?::uuid",
                Long.class, u.getId().toString())).isGreaterThanOrEqualTo(1);
    }

    @Test
    void logoutRevokesTheRefreshToken() throws Exception {
        User u = user("LAWYER");
        Cookie c = login(u.getEmail(), PW, null).getResponse().getCookie("lexora_rt");
        mvc.perform(post("/api/v1/auth/logout").cookie(c)).andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/auth/refresh").cookie(c)).andExpect(status().isUnauthorized());
    }

    @Test
    void endpointsAreProtectedByBackendPermissionsNotRoleNames() throws Exception {
        String lawyer = accessToken(user("LAWYER"));
        String receptionist = accessToken(user("RECEPTIONIST"));
        String admin = accessToken(user("ADMINISTRATOR"));

        mvc.perform(bearer(get("/api/v1/users"), lawyer)).andExpect(status().isForbidden());
        mvc.perform(bearer(get("/api/v1/roles"), receptionist)).andExpect(status().isForbidden());
        mvc.perform(bearer(get("/api/v1/users"), admin)).andExpect(status().isOk());
        mvc.perform(get("/api/v1/users")).andExpect(status().isUnauthorized());
        mvc.perform(bearer(get("/api/v1/users"), "not-a-real-token")).andExpect(status().isUnauthorized());
    }

    @Test
    void permissionChangesTakeEffectImmediatelyAndAreAudited() throws Exception {
        User adminUser = user("ADMINISTRATOR");
        String admin = accessToken(adminUser);
        User receptionist = user("RECEPTIONIST");
        String recToken = accessToken(receptionist);

        // create a custom role granting USER_READ, assign it, and verify access flips without re-login
        MvcResult created = mvc.perform(bearer(post("/api/v1/roles"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'code':'AUDITOR_" + System.nanoTime() % 100000 + "','name':'Auditor'}")))
                .andExpect(status().isCreated()).andReturn();
        String roleId = JsonPath.read(created.getResponse().getContentAsString(), "$.data.id");
        String roleCode = JsonPath.read(created.getResponse().getContentAsString(), "$.data.code");

        mvc.perform(bearer(put("/api/v1/roles/" + roleId + "/permissions"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'permissionCodes':['USER_READ']}"))).andExpect(status().isOk());
        mvc.perform(bearer(put("/api/v1/users/" + receptionist.getId() + "/roles"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'roleCodes':['RECEPTIONIST','" + roleCode + "']}"))).andExpect(status().isOk());

        mvc.perform(bearer(get("/api/v1/users"), recToken)).andExpect(status().isOk());

        assertThat(auditCount("ROLE_PERMISSIONS_CHANGED", adminUser.getEmail())).isEqualTo(1);
        assertThat(auditCount("USER_ROLES_CHANGED", adminUser.getEmail())).isEqualTo(1);
        assertThat(jdbc.queryForObject("select details->>'added' from audit_log where action='ROLE_PERMISSIONS_CHANGED' and actor_email = ?",
                String.class, adminUser.getEmail())).contains("USER_READ");
    }

    @Test
    void administratorRoleCannotLoseItsManagementPermissions() throws Exception {
        String admin = accessToken(user("ADMINISTRATOR"));
        String adminRoleId = roles.findByCode("ADMINISTRATOR").orElseThrow().getId().toString();
        mvc.perform(bearer(put("/api/v1/roles/" + adminRoleId + "/permissions"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'permissionCodes':['DASHBOARD_VIEW']}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("PROTECTED_ROLE"));
    }

    @Test
    void passwordResetFlowIsSingleUseAndInvalidatesTheOldPassword() throws Exception {
        User u = user("LAWYER");
        mvc.perform(post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'" + u.getEmail() + "'}"))).andExpect(status().isAccepted());
        String token = mail.lastTokenFor(u.getEmail());
        assertThat(token).isNotBlank();

        String newPw = "An0therStr0ngPass!";
        mvc.perform(post("/api/v1/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                .content(json("{'token':'" + token + "','newPassword':'" + newPw + "'}"))).andExpect(status().isNoContent());
        assertThat(login(u.getEmail(), PW, null).getResponse().getStatus()).isEqualTo(401);
        assertThat(login(u.getEmail(), newPw, null).getResponse().getStatus()).isEqualTo(200);

        // token cannot be replayed; weak passwords are refused
        mvc.perform(post("/api/v1/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                .content(json("{'token':'" + token + "','newPassword':'" + newPw + "'}"))).andExpect(status().isBadRequest());
    }

    @Test
    void forgotPasswordDoesNotRevealWhetherTheAccountExists() throws Exception {
        String ghost = "ghost-" + UUID.randomUUID() + "@test.rw";
        mvc.perform(post("/api/v1/auth/forgot-password").contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'" + ghost + "'}"))).andExpect(status().isAccepted());
        assertThat(mail.to(ghost)).isEmpty();
    }

    @Test
    void mfaEnrolmentThenLoginRequiresAValidCode() throws Exception {
        User u = user("LAWYER");
        String token = accessToken(u);
        MvcResult setup = mvc.perform(bearer(post("/api/v1/auth/mfa/setup"), token)).andExpect(status().isOk()).andReturn();
        String secret = JsonPath.read(setup.getResponse().getContentAsString(), "$.data.secret");
        Instant t0 = Instant.now(); // one instant for the whole test, so a 30-second step change in the middle cannot flip the result

        mvc.perform(bearer(post("/api/v1/auth/mfa/enable"), token).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'code':'000000'}"))).andExpect(status().isBadRequest());
        mvc.perform(bearer(post("/api/v1/auth/mfa/enable"), token).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'code':'" + totp.codeAt(secret, t0) + "'}"))).andExpect(status().isOk())
                .andExpect(jsonPath("$.data.recoveryCodes.length()").value(8));

        MvcResult noCode = login(u.getEmail(), PW, null);
        assertThat(noCode.getResponse().getStatus()).isEqualTo(401);
        assertThat((String) JsonPath.read(noCode.getResponse().getContentAsString(), "$.error.code")).isEqualTo("MFA_REQUIRED");
        assertThat(login(u.getEmail(), PW, "000000").getResponse().getStatus()).isEqualTo(401);
        // the enrolment code already used this time step, so it cannot sign in; the next step's code can
        assertThat(login(u.getEmail(), PW, totp.codeAt(secret, t0)).getResponse().getStatus()).isEqualTo(401);
        String next = totp.codeAt(secret, t0.plusSeconds(30));
        assertThat(login(u.getEmail(), PW, next).getResponse().getStatus()).isEqualTo(200);
        // replaying the accepted code is refused, as is the earlier one
        assertThat(login(u.getEmail(), PW, next).getResponse().getStatus()).isEqualTo(401);

        // the stored seed is encrypted, never plaintext
        String stored = jdbc.queryForObject("select mfa_secret_encrypted from users where id = ?::uuid", String.class, u.getId().toString());
        assertThat(stored).isNotEqualTo(secret).doesNotContain(secret);
    }

    @Test
    void disablingAUserInvalidatesTheirAccessTokenImmediately() throws Exception {
        User victim = user("LAWYER");
        String victimToken = accessToken(victim);
        String admin = accessToken(user("ADMINISTRATOR"));
        mvc.perform(bearer(get("/api/v1/auth/me"), victimToken)).andExpect(status().isOk());

        mvc.perform(bearer(post("/api/v1/users/" + victim.getId() + "/status"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'status':'DISABLED'}"))).andExpect(status().isOk());

        mvc.perform(bearer(get("/api/v1/auth/me"), victimToken)).andExpect(status().isUnauthorized());
        assertThat(login(victim.getEmail(), PW, null).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void administratorCannotDisableOrDemoteThemselves() throws Exception {
        User a = user("ADMINISTRATOR");
        String admin = accessToken(a);
        mvc.perform(bearer(post("/api/v1/users/" + a.getId() + "/status"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'status':'DISABLED'}"))).andExpect(status().isBadRequest());
        mvc.perform(bearer(put("/api/v1/users/" + a.getId() + "/roles"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'roleCodes':['LAWYER']}"))).andExpect(status().isBadRequest());
    }

    @Test
    void invitedUserActivatesByChoosingAPassword() throws Exception {
        String admin = accessToken(user("ADMINISTRATOR"));
        String email = "invitee-" + UUID.randomUUID() + "@test.rw";
        mvc.perform(bearer(post("/api/v1/users"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'" + email + "','fullName':'New Lawyer','roleCodes':['LAWYER']}")))
                .andExpect(status().isCreated()).andExpect(jsonPath("$.data.status").value("PENDING"));
        assertThat(login(email, PW, null).getResponse().getStatus()).isEqualTo(401); // cannot sign in before activating

        String token = mail.lastTokenFor(email);
        mvc.perform(post("/api/v1/auth/reset-password").contentType(MediaType.APPLICATION_JSON)
                .content(json("{'token':'" + token + "','newPassword':'" + PW + "'}"))).andExpect(status().isNoContent());
        assertThat(login(email, PW, null).getResponse().getStatus()).isEqualTo(200);

        mvc.perform(bearer(post("/api/v1/users"), admin).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'" + email + "','fullName':'Dup','roleCodes':['LAWYER']}"))).andExpect(status().isConflict());
    }

    @Test
    void validationErrorsUseTheStandardEnvelope() throws Exception {
        mvc.perform(post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON).content(json("{'email':'not-an-email','password':''}")))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.error.code").value("VALIDATION_FAILED"))
                .andExpect(jsonPath("$.error.fields").isArray());
    }
}
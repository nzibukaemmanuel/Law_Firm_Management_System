package rw.lexora.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** A person can see where they are signed in and end the other sign-ins. */
class SessionsIntegrationTest extends ApiTestBase {
    static final String CHROME = "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 Chrome/120.0 Safari/537.36";
    static final String PHONE = "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36";

    private MvcResult signIn(User u, String agent) throws Exception {
        return mvc.perform(post("/api/v1/auth/login").header("User-Agent", agent).contentType(MediaType.APPLICATION_JSON)
                .content(json("{'email':'%s','password':'%s'}".formatted(u.getEmail(), PW)))).andExpect(status().isOk()).andReturn();
    }

    private String access(MvcResult r) throws Exception { return JsonPath.read(r.getResponse().getContentAsString(), "$.data.accessToken"); }

    private Cookie cookie(MvcResult r) { return r.getResponse().getCookie("lexora_rt"); }

    private String sessions(MvcResult me) throws Exception {
        return mvc.perform(get("/api/v1/auth/sessions").header("Authorization", "Bearer " + access(me)).cookie(cookie(me)))
                .andExpect(status().isOk()).andReturn().getResponse().getContentAsString();
    }

    @Test
    void listsEverySignInWithADeviceNameAndMarksTheCurrentOne() throws Exception {
        User u = user("LAWYER");
        MvcResult laptop = signIn(u, CHROME);
        signIn(u, PHONE);
        String body = sessions(laptop);
        assertThat(JsonPath.<List<String>>read(body, "$.data[*].device")).containsExactlyInAnyOrder("Chrome on Windows", "Chrome on Android");
        assertThat(JsonPath.<List<String>>read(body, "$.data[?(@.current==true)].device")).containsExactly("Chrome on Windows");
        mvc.perform(get("/api/v1/auth/sessions")).andExpect(status().isUnauthorized());
    }

    @Test
    void endingAnotherSignInStopsItRenewingAndLeavesTheCurrentOne() throws Exception {
        User u = user("LAWYER");
        MvcResult laptop = signIn(u, CHROME);
        MvcResult phone = signIn(u, PHONE);
        String phoneId = JsonPath.<List<String>>read(sessions(laptop), "$.data[?(@.device=='Chrome on Android')].id").get(0);
        mvc.perform(delete("/api/v1/auth/sessions/" + phoneId).header("Authorization", "Bearer " + access(laptop)).cookie(cookie(laptop)))
                .andExpect(status().isNoContent());
        mvc.perform(post("/api/v1/auth/refresh").cookie(cookie(phone))).andExpect(status().isUnauthorized());
        assertThat(JsonPath.<List<String>>read(sessions(laptop), "$.data[*].device")).containsExactly("Chrome on Windows");
        String mine = JsonPath.<List<String>>read(sessions(laptop), "$.data[0].id").get(0).toString();
        mvc.perform(delete("/api/v1/auth/sessions/" + mine).header("Authorization", "Bearer " + access(laptop)).cookie(cookie(laptop)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("CURRENT_SESSION"));
    }

    @Test
    void aPersonCannotEndSomeoneElsesSignIn() throws Exception {
        MvcResult a = signIn(user("LAWYER"), CHROME);
        User other = user("LAWYER");
        MvcResult b = signIn(other, PHONE);
        String theirs = JsonPath.<List<String>>read(sessions(b), "$.data[0].id").get(0).toString();
        mvc.perform(delete("/api/v1/auth/sessions/" + theirs).header("Authorization", "Bearer " + access(a)).cookie(cookie(a)))
                .andExpect(status().isNotFound());
        mvc.perform(post("/api/v1/auth/refresh").cookie(cookie(b))).andExpect(status().isOk());
    }

    @Test
    void endOthersKeepsOnlyTheSignInThatAsked() throws Exception {
        User u = user("LAWYER");
        MvcResult laptop = signIn(u, CHROME);
        MvcResult phone = signIn(u, PHONE);
        MvcResult tablet = signIn(u, PHONE);
        mvc.perform(post("/api/v1/auth/sessions/end-others").header("Authorization", "Bearer " + access(laptop)).cookie(cookie(laptop)))
                .andExpect(status().isOk()).andExpect(jsonPath("$.data.ended").value(2));
        mvc.perform(post("/api/v1/auth/refresh").cookie(cookie(phone))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh").cookie(cookie(tablet))).andExpect(status().isUnauthorized());
        mvc.perform(post("/api/v1/auth/refresh").cookie(cookie(laptop))).andExpect(status().isOk());
        // without the cookie the server cannot tell which sign-in is the caller's, so it refuses rather than end everything
        mvc.perform(post("/api/v1/auth/sessions/end-others").header("Authorization", "Bearer " + access(laptop)))
                .andExpect(status().isBadRequest()).andExpect(jsonPath("$.error.code").value("CURRENT_SESSION_UNKNOWN"));
    }
}

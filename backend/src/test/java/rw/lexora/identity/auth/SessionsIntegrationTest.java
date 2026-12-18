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
}

package rw.lexora.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.*;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.*;

import com.jayway.jsonpath.JsonPath;
import jakarta.servlet.http.Cookie;
import org.junit.jupiter.api.Test;
import org.springframework.http.MediaType;
import org.springframework.test.web.servlet.MvcResult;
import rw.lexora.identity.domain.User;
import rw.lexora.support.ApiTestBase;

/** The mobile app cannot use the browser cookie, so it gets the refresh token in the body, and only on request. */
class MobileAuthIntegrationTest extends ApiTestBase {
    private static final String H = "X-Lexora-Client";

    private MvcResult login(User u, boolean mobile) throws Exception {
        var b = post("/api/v1/auth/login").contentType(MediaType.APPLICATION_JSON)
                .content("{\"email\":\"%s\",\"password\":\"%s\"}".formatted(u.getEmail(), PW));
        if (mobile) b.header(H, "mobile");
        return mvc.perform(b).andReturn();
    }

    private MvcResult refresh(String token, boolean mobile, Cookie cookie) throws Exception {
        var b = post("/api/v1/auth/refresh");
        if (mobile) b.header(H, "mobile");
        if (cookie != null) b.cookie(cookie);
        if (token != null) b.contentType(MediaType.APPLICATION_JSON).content("{\"refreshToken\":\"" + token + "\"}");
        return mvc.perform(b).andReturn();
    }

    @Test
    void mobileLoginReturnsTheRefreshTokenInTheBodyAndSetsNoCookie() throws Exception {
        MvcResult r = login(user("LAWYER"), true);
        assertThat(r.getResponse().getStatus()).isEqualTo(200);
        assertThat((String) JsonPath.read(r.getResponse().getContentAsString(), "$.data.refreshToken")).isNotBlank();
        assertThat(r.getResponse().getCookie("lexora_rt")).isNull();
        assertThat(r.getResponse().getHeader("Set-Cookie")).isNull();
    }

    @Test
    void aBrowserLoginNeverExposesTheRefreshTokenInTheBody() throws Exception {
        MvcResult r = login(user("LAWYER"), false);
        assertThat(r.getResponse().getContentAsString()).doesNotContain("refreshToken");
        assertThat(r.getResponse().getCookie("lexora_rt")).isNotNull();
    }

    @Test
    void mobileRefreshRotatesAndReuseRevokesTheSession() throws Exception {
        String first = JsonPath.read(login(user("LAWYER"), true).getResponse().getContentAsString(), "$.data.refreshToken");
        MvcResult second = refresh(first, true, null);
        assertThat(second.getResponse().getStatus()).isEqualTo(200);
        String rotated = JsonPath.read(second.getResponse().getContentAsString(), "$.data.refreshToken");
        assertThat(rotated).isNotEqualTo(first);
        assertThat(JsonPath.<String>read(second.getResponse().getContentAsString(), "$.data.accessToken")).isNotBlank();

        assertThat(refresh(first, true, null).getResponse().getStatus()).isEqualTo(401);   // reuse is detected
        assertThat(refresh(rotated, true, null).getResponse().getStatus()).isEqualTo(401); // and the whole family dies
    }

    @Test
    void mobileModeIgnoresTheCookieAndBrowserModeIgnoresTheBody() throws Exception {
        User u = user("LAWYER");
        Cookie browser = login(u, false).getResponse().getCookie("lexora_rt");
        String mobileToken = JsonPath.read(login(u, true).getResponse().getContentAsString(), "$.data.refreshToken");

        // A script that asks for mobile mode cannot use the browser's cookie to get a refresh token out.
        assertThat(refresh(null, true, browser).getResponse().getStatus()).isEqualTo(401);
        // A browser request carrying a mobile token in the body does not use it.
        assertThat(refresh(mobileToken, false, null).getResponse().getStatus()).isEqualTo(401);
        // Each still works on its own channel.
        assertThat(refresh(mobileToken, true, null).getResponse().getStatus()).isEqualTo(200);
        assertThat(refresh(null, false, browser).getResponse().getStatus()).isEqualTo(200);
    }

    @Test
    void mobileLogoutRevokesTheToken() throws Exception {
        String token = JsonPath.read(login(user("LAWYER"), true).getResponse().getContentAsString(), "$.data.refreshToken");
        mvc.perform(post("/api/v1/auth/logout").header(H, "mobile").contentType(MediaType.APPLICATION_JSON)
                .content("{\"refreshToken\":\"" + token + "\"}")).andExpect(status().isNoContent());
        assertThat(refresh(token, true, null).getResponse().getStatus()).isEqualTo(401);
    }

    @Test
    void corsAllowsTheMobileHeaderFromTheConfiguredOriginOnly() throws Exception {
        mvc.perform(options("/api/v1/auth/login").header("Origin", "http://localhost:4200")
                        .header("Access-Control-Request-Method", "POST").header("Access-Control-Request-Headers", "x-lexora-client,content-type"))
                .andExpect(status().isOk()).andExpect(header().string("Access-Control-Allow-Headers", org.hamcrest.Matchers.equalToIgnoringCase("x-lexora-client, content-type")));
        mvc.perform(options("/api/v1/auth/login").header("Origin", "https://evil.example")
                .header("Access-Control-Request-Method", "POST")).andExpect(status().isForbidden());
    }
}

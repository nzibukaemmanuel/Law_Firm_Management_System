package rw.lexora.identity.security;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

class RateLimitFilterTest {
    private int call(RateLimitFilter f, String ip, String path) throws Exception {
        var req = new MockHttpServletRequest("POST", path);
        req.setRequestURI(path);
        req.setRemoteAddr(ip);
        var res = new MockHttpServletResponse();
        f.doFilter(req, res, new MockFilterChain());
        return res.getStatus();
    }

    @Test
    void blocksAfterLimitPerIpAndPath() throws Exception {
        var f = new RateLimitFilter(2);
        assertThat(call(f, "10.0.0.1", "/api/v1/auth/login")).isEqualTo(200);
        assertThat(call(f, "10.0.0.1", "/api/v1/auth/login")).isEqualTo(200);
        assertThat(call(f, "10.0.0.1", "/api/v1/auth/login")).isEqualTo(429);
        assertThat(call(f, "10.0.0.2", "/api/v1/auth/login")).isEqualTo(200); // other client unaffected
        assertThat(call(f, "10.0.0.1", "/api/v1/clients")).isEqualTo(200);    // unlimited path
    }
}
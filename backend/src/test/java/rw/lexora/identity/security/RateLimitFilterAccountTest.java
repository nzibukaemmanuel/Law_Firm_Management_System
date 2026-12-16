package rw.lexora.identity.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockFilterChain;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;

/** The sign-in limit is per caller address and also per account, and the real address is read through the trusted proxies. */
class RateLimitFilterAccountTest {
    private static final ClientAddress PROXIES = new ClientAddress("172.16.0.0/12");

    private int login(RateLimitFilter f, String socket, String forwardedFor, String email) throws Exception {
        byte[] body = ("{\"email\":\"" + email + "\",\"password\":\"x\"}").getBytes(StandardCharsets.UTF_8);
        var req = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        req.setRequestURI("/api/v1/auth/login");
        req.setRemoteAddr(socket);
        req.setContent(body);
        req.setContentType("application/json");
        if (forwardedFor != null) req.addHeader("X-Forwarded-For", forwardedFor);
        var res = new MockHttpServletResponse();
        var chain = new MockFilterChain();
        f.doFilter(req, res, chain);
        if (res.getStatus() == 200) { // the controller must still be able to read the body
            assertThat(new String(chain.getRequest().getInputStream().readAllBytes(), StandardCharsets.UTF_8)).contains(email);
        }
        return res.getStatus();
    }

    @Test
    void staffBehindOneProxyDoNotShareOneCountAnyMore() throws Exception {
        var f = new RateLimitFilter(new MemoryRateCounter(), PROXIES, 2, 1000);
        // three different people, all arriving through the same web container
        assertThat(login(f, "172.18.0.5", "41.186.1.1", "a@firm.rw")).isEqualTo(200);
        assertThat(login(f, "172.18.0.5", "41.186.1.2", "b@firm.rw")).isEqualTo(200);
        assertThat(login(f, "172.18.0.5", "41.186.1.3", "c@firm.rw")).isEqualTo(200);
        // one address tries again and again and is stopped, without touching the others
        assertThat(login(f, "172.18.0.5", "41.186.1.1", "a@firm.rw")).isEqualTo(200);
        assertThat(login(f, "172.18.0.5", "41.186.1.1", "a@firm.rw")).isEqualTo(429);
        assertThat(login(f, "172.18.0.5", "41.186.1.2", "b@firm.rw")).isEqualTo(200);
    }

    @Test
    void anAttackerSpreadingOverManyAddressesIsStillSlowedPerAccount() throws Exception {
        var f = new RateLimitFilter(new MemoryRateCounter(), PROXIES, 1000, 3);
        for (int i = 1; i <= 3; i++) assertThat(login(f, "172.18.0.5", "41.186.2." + i, "Victim@Firm.rw")).isEqualTo(200);
        assertThat(login(f, "172.18.0.5", "41.186.2.99", "victim@firm.rw")).isEqualTo(429); // same account, new address, case ignored
        assertThat(login(f, "172.18.0.5", "41.186.2.99", "someone.else@firm.rw")).isEqualTo(200);
    }

    @Test
    void aForgedHeaderFromAnOutsideCallerDoesNotGiveAFreshCount() throws Exception {
        var f = new RateLimitFilter(new MemoryRateCounter(), PROXIES, 2, 1000);
        assertThat(login(f, "41.186.9.9", "1.1.1.1", "a@firm.rw")).isEqualTo(200);
        assertThat(login(f, "41.186.9.9", "2.2.2.2", "a@firm.rw")).isEqualTo(200);
        assertThat(login(f, "41.186.9.9", "3.3.3.3", "a@firm.rw")).isEqualTo(429);
    }
}

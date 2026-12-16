package rw.lexora.identity.security;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;

class ClientAddressTest {
    private static MockHttpServletRequest req(String socket, String forwarded) {
        var r = new MockHttpServletRequest("POST", "/api/v1/auth/login");
        r.setRemoteAddr(socket);
        if (forwarded != null) r.addHeader("X-Forwarded-For", forwarded);
        return r;
    }

    private final ClientAddress proxies = new ClientAddress("172.16.0.0/12, 10.0.0.0/8");

    @Test
    void theClientBehindATrustedProxyIsTheForwardedAddress() {
        assertThat(proxies.resolve(req("172.18.0.5", "41.186.10.20"))).isEqualTo("41.186.10.20");
    }

    @Test
    void aHeaderFromAnyoneElseIsIgnored() {
        assertThat(proxies.resolve(req("41.186.99.9", "1.2.3.4"))).isEqualTo("41.186.99.9"); // forged by a direct caller
    }

    @Test
    void aForgedLeftmostValueDoesNotWinWhenTheProxyAppendsTheRealOne() {
        assertThat(proxies.resolve(req("172.18.0.5", "6.6.6.6, 41.186.10.20"))).isEqualTo("41.186.10.20");
    }

    @Test
    void severalTrustedHopsAreSkippedFromTheRight() {
        assertThat(proxies.resolve(req("172.18.0.5", "41.186.10.20, 10.1.2.3"))).isEqualTo("41.186.10.20");
    }

    @Test
    void withoutTrustedProxiesTheSocketAddressIsAlwaysUsedAndNamesInTheHeaderAreNeverLookedUp() {
        assertThat(new ClientAddress("").resolve(req("172.18.0.5", "41.186.10.20"))).isEqualTo("172.18.0.5");
        assertThat(proxies.resolve(req("172.18.0.5", "evil.example.com"))).isEqualTo("172.18.0.5");
    }

    @Test
    void aBadSettingIsRefusedAtStartup() {
        assertThatThrownBy(() -> new ClientAddress("not-an-ip/99x")).isInstanceOf(IllegalArgumentException.class);
    }
}

package rw.lexora.identity.security;

import static org.assertj.core.api.Assertions.assertThat;

import java.time.Instant;
import org.junit.jupiter.api.Test;

class TotpServiceTest {
    private final TotpService totp = new TotpService();
    // RFC 6238 test secret: ASCII "12345678901234567890"
    private static final String RFC_SECRET = "GEZDGNBVGY3TQOJQGEZDGNBVGY3TQOJQ";

    @Test
    void matchesRfc6238Vector() {
        assertThat(totp.codeAt(RFC_SECRET, Instant.ofEpochSecond(59))).isEqualTo("287082");
        assertThat(totp.codeAt(RFC_SECRET, Instant.ofEpochSecond(1111111109L))).isEqualTo("081804");
    }

    @Test
    void acceptsAdjacentStepButRejectsOthers() {
        Instant now = Instant.ofEpochSecond(1_700_000_000L);
        String code = totp.codeAt(RFC_SECRET, now);
        assertThat(totp.verify(RFC_SECRET, code, now.plusSeconds(30))).isTrue();
        assertThat(totp.verify(RFC_SECRET, code, now.plusSeconds(120))).isFalse();
        assertThat(totp.verify(RFC_SECRET, "abc123", now)).isFalse();
        assertThat(totp.verify(RFC_SECRET, null, now)).isFalse();
    }

    @Test
    void generatedSecretsRoundTrip() {
        String secret = totp.newSecret();
        assertThat(secret).matches("[A-Z2-7]{32}");
        assertThat(totp.verify(secret, totp.codeAt(secret, Instant.now()))).isTrue();
    }
}
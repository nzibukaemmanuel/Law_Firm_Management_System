package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;

import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.condition.EnabledIfEnvironmentVariable;

/**
 * Runs against a real ClamAV daemon. Skipped unless CLAMAV_TEST_HOST is set, so the normal build needs no scanner:
 * <pre>docker run -d -p 3311:3310 clamav/clamav:stable
 * CLAMAV_TEST_HOST=localhost CLAMAV_TEST_PORT=3311 ./mvnw test -Dtest=ClamAvScannerLiveTest</pre>
 * The EICAR string is the industry-standard harmless test file that every scanner reports as a virus.
 */
@EnabledIfEnvironmentVariable(named = "CLAMAV_TEST_HOST", matches = ".+")
class ClamAvScannerLiveTest {
    private static final String EICAR =
            "X5O!P%@AP[4\\PZX54(P^)7CC)7}$EICAR-STANDARD-ANTIVIRUS-TEST-FILE!$H+H*";

    private static ClamAvScanner scanner() {
        String port = System.getenv().getOrDefault("CLAMAV_TEST_PORT", "3310");
        return new ClamAvScanner(System.getenv("CLAMAV_TEST_HOST"), Integer.parseInt(port), 60);
    }

    @Test
    void cleanFileIsAccepted() throws Exception {
        var result = scanner().scan("An ordinary engagement letter.".getBytes(StandardCharsets.UTF_8));
        assertThat(result.clean()).isTrue();
    }

    @Test
    void testVirusIsFoundAndNamed() throws Exception {
        var result = scanner().scan(EICAR.getBytes(StandardCharsets.US_ASCII));
        assertThat(result.clean()).isFalse();
        assertThat(result.signature()).containsIgnoringCase("eicar");
    }

    @Test
    void largeCleanFileIsStreamedInSeveralChunks() throws Exception {
        var result = scanner().scan(new byte[5 * 1024 * 1024]);
        assertThat(result.clean()).isTrue();
    }
}

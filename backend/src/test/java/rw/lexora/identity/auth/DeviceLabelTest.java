package rw.lexora.identity.auth;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;

class DeviceLabelTest {
    @Test
    void namesTheBrowserAndSystem() {
        assertThat(DeviceLabel.of("Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0 Safari/537.36")).isEqualTo("Chrome on Windows");
        assertThat(DeviceLabel.of("Mozilla/5.0 (Windows NT 10.0) AppleWebKit/537.36 Chrome/120.0 Safari/537.36 Edg/120.0")).isEqualTo("Edge on Windows");
        assertThat(DeviceLabel.of("Mozilla/5.0 (Macintosh; Intel Mac OS X 10_15_7) AppleWebKit/605.1.15 Version/17.0 Safari/605.1.15")).isEqualTo("Safari on macOS");
        assertThat(DeviceLabel.of("Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120.0 Mobile Safari/537.36")).isEqualTo("Chrome on Android");
        assertThat(DeviceLabel.of("Mozilla/5.0 (X11; Linux x86_64; rv:121.0) Gecko/20100101 Firefox/121.0")).isEqualTo("Firefox on Linux");
    }

    @Test
    void fallsBackWhenNothingIsKnown() {
        assertThat(DeviceLabel.of(null)).isEqualTo("Unknown device");
        assertThat(DeviceLabel.of("  ")).isEqualTo("Unknown device");
        assertThat(DeviceLabel.of("curl/8.0")).isEqualTo("Unknown device");
        assertThat(DeviceLabel.of("okhttp/4 (Linux)")).isEqualTo("Linux");
    }
}

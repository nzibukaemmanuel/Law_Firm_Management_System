package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;

import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.junit.jupiter.api.Test;

/** The status check asks the scanner PING and expects PONG. */
class ClamAvScannerPingTest {
    @Test
    void answersPongMeansReachable() throws Exception {
        try (ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress())) {
            Thread t = new Thread(() -> {
                try (Socket s = server.accept()) {
                    byte[] cmd = s.getInputStream().readNBytes(6);
                    if (new String(cmd, StandardCharsets.US_ASCII).equals("zPING\0")) {
                        s.getOutputStream().write("PONG\0".getBytes(StandardCharsets.US_ASCII));
                    }
                } catch (Exception ignored) { /* the test reports the outcome */ }
            });
            t.start();
            assertThat(new ClamAvScanner("127.0.0.1", server.getLocalPort(), 5).reachable()).isTrue();
            t.join(2000);
        }
    }

    @Test
    void nothingListeningMeansNotReachable() throws Exception {
        int port;
        try (ServerSocket s = new ServerSocket(0)) { port = s.getLocalPort(); }
        assertThat(new ClamAvScanner("127.0.0.1", port, 5).reachable()).isFalse();
    }
}

package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import org.junit.jupiter.api.Test;

/** Talks to a stand-in that speaks clamd's INSTREAM protocol, so the framing is checked without a real ClamAV. */
class ClamAvScannerTest {
    /** Accepts one connection, reads a full INSTREAM request, answers with {@code reply}. */
    private static ServerSocket fakeClamd(String reply, AtomicReference<byte[]> received, AtomicReference<String> command,
                                          AtomicInteger chunks) throws IOException {
        ServerSocket server = new ServerSocket(0, 1, InetAddress.getLoopbackAddress());
        Thread t = new Thread(() -> {
            try (Socket s = server.accept()) {
                DataInputStream in = new DataInputStream(s.getInputStream());
                byte[] cmd = new byte[10];
                in.readFully(cmd);
                command.set(new String(cmd, StandardCharsets.US_ASCII));
                ByteArrayOutputStream body = new ByteArrayOutputStream();
                while (true) {
                    int len = in.readInt();
                    if (len == 0) break;
                    chunks.incrementAndGet();
                    byte[] c = new byte[len];
                    in.readFully(c);
                    body.write(c);
                }
                received.set(body.toByteArray());
                s.getOutputStream().write(reply.getBytes(StandardCharsets.US_ASCII));
            } catch (IOException ignored) {
                // the test asserts on what was received
            }
        });
        t.setDaemon(true);
        t.start();
        return server;
    }

    @Test
    void cleanFileIsStreamedInChunksAndReportedClean() throws Exception {
        AtomicReference<byte[]> got = new AtomicReference<>();
        AtomicReference<String> cmd = new AtomicReference<>();
        AtomicInteger chunks = new AtomicInteger();
        byte[] content = new byte[200_000];
        for (int i = 0; i < content.length; i++) content[i] = (byte) (i % 251);
        try (ServerSocket server = fakeClamd("stream: OK\0", got, cmd, chunks)) {
            var result = new ClamAvScanner("127.0.0.1", server.getLocalPort(), 10).scan(content);
            assertThat(result.clean()).isTrue();
            assertThat(cmd.get()).isEqualTo("zINSTREAM\0");
            assertThat(got.get()).isEqualTo(content);
            assertThat(chunks.get()).isEqualTo(4); // 64 KB chunks: 200,000 bytes
        }
    }

    @Test
    void infectedFileReportsTheSignature() throws Exception {
        try (ServerSocket server = fakeClamd("stream: Eicar-Test-Signature FOUND\0", new AtomicReference<>(),
                new AtomicReference<>(), new AtomicInteger())) {
            var result = new ClamAvScanner("127.0.0.1", server.getLocalPort(), 10).scan("x".getBytes());
            assertThat(result.clean()).isFalse();
            assertThat(result.signature()).isEqualTo("Eicar-Test-Signature");
        }
    }

    @Test
    void anErrorReplyOrAnUnreachableScannerIsAnIoFailureNotAPass() throws Exception {
        try (ServerSocket server = fakeClamd("INSTREAM size limit exceeded. ERROR\0", new AtomicReference<>(),
                new AtomicReference<>(), new AtomicInteger())) {
            assertThatThrownBy(() -> new ClamAvScanner("127.0.0.1", server.getLocalPort(), 10).scan("x".getBytes()))
                    .isInstanceOf(IOException.class);
        }
        assertThatThrownBy(() -> new ClamAvScanner("127.0.0.1", 1, 2).scan("x".getBytes())).isInstanceOf(IOException.class);
        assertThatThrownBy(() -> ClamAvScanner.parse("")).isInstanceOf(IOException.class);
    }

    @Test
    void productionRefusesToStartWithoutAScanner() {
        assertThatThrownBy(() -> new NoVirusScanner(true)).isInstanceOf(IllegalStateException.class);
        assertThat(new NoVirusScanner(false).scan(new byte[] {1}).clean()).isTrue();
    }
}

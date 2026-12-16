package rw.lexora.documents;

import static org.assertj.core.api.Assertions.assertThat;

import com.sun.net.httpserver.HttpServer;
import java.net.InetSocketAddress;
import org.junit.jupiter.api.Test;

/** The System status page asks the converter whether it is up. */
class OfficePreviewConverterReachableTest {
    private HttpServer server(int status) throws Exception {
        HttpServer s = HttpServer.create(new InetSocketAddress("127.0.0.1", 0), 0);
        s.createContext("/health", ex -> { ex.sendResponseHeaders(status, -1); ex.close(); });
        s.start();
        return s;
    }

    @Test
    void reachableOnlyWhenTheHealthAddressSaysOk() throws Exception {
        HttpServer ok = server(200);
        HttpServer broken = server(503);
        try {
            assertThat(new OfficePreviewConverter("http://127.0.0.1:" + ok.getAddress().getPort(), 5, 20).reachable()).isTrue();
            assertThat(new OfficePreviewConverter("http://127.0.0.1:" + broken.getAddress().getPort() + "/", 5, 20).reachable()).isFalse();
        } finally {
            ok.stop(0);
            broken.stop(0);
        }
    }

    @Test
    void notReachableWhenNothingListensOrItIsNotConfigured() {
        assertThat(new OfficePreviewConverter("http://127.0.0.1:1", 5, 20).reachable()).isFalse();
        assertThat(new OfficePreviewConverter("", 5, 20).reachable()).isFalse();
    }
}

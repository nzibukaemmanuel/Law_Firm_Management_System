package rw.lexora.documents;

import java.io.DataOutputStream;
import java.io.IOException;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.stereotype.Component;

/**
 * Scans with a ClamAV daemon over its INSTREAM protocol (clamd, TCP). The file is streamed in chunks and never written
 * to the scanner's disk by this application. Used when ANTIVIRUS_HOST is set.
 */
@Component
@ConditionalOnExpression("'${lexora.antivirus.host:}' != ''")
public class ClamAvScanner implements VirusScanner {
    private static final int CHUNK = 64 * 1024;

    private final String host;
    private final int port;
    private final int timeoutMillis;

    public ClamAvScanner(@Value("${lexora.antivirus.host}") String host,
                         @Value("${lexora.antivirus.port:3310}") int port,
                         @Value("${lexora.antivirus.timeout-seconds:60}") int timeoutSeconds) {
        this.host = host;
        this.port = port;
        this.timeoutMillis = timeoutSeconds * 1000;
    }

    @Override
    public ScanResult scan(byte[] content) throws IOException {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), Math.min(timeoutMillis, 10_000));
            socket.setSoTimeout(timeoutMillis);
            DataOutputStream out = new DataOutputStream(socket.getOutputStream());
            out.write("zINSTREAM\0".getBytes(StandardCharsets.US_ASCII));
            for (int off = 0; off < content.length; off += CHUNK) {
                int len = Math.min(CHUNK, content.length - off);
                out.writeInt(len);
                out.write(content, off, len);
            }
            out.writeInt(0);
            out.flush();
            return parse(new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII));
        }
    }

    /** Asks the daemon PING and expects PONG. Never throws: a scanner that cannot be reached is simply not reachable. */
    @Override
    public boolean reachable() {
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(host, port), 5_000);
            socket.setSoTimeout(5_000);
            socket.getOutputStream().write("zPING\0".getBytes(StandardCharsets.US_ASCII));
            socket.getOutputStream().flush();
            return new String(socket.getInputStream().readAllBytes(), StandardCharsets.US_ASCII).contains("PONG");
        } catch (IOException e) {
            return false;
        }
    }

    /** Replies look like "stream: OK", "stream: Eicar-Signature FOUND" or "... ERROR". Anything else is an error. */
    static ScanResult parse(String reply) throws IOException {
        String r = reply.replace("\0", "").trim();
        if (r.endsWith(" OK")) return ScanResult.ok();
        if (r.endsWith(" FOUND")) {
            String sig = r.substring(0, r.length() - " FOUND".length());
            int colon = sig.indexOf(':');
            return ScanResult.infected(colon >= 0 ? sig.substring(colon + 1).trim() : sig.trim());
        }
        throw new IOException("The virus scanner gave an unusable answer");
    }
}

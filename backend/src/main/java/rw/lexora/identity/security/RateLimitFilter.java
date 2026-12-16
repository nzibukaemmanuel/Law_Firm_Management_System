package rw.lexora.identity.security;

import jakarta.servlet.FilterChain;
import jakarta.servlet.ReadListener;
import jakarta.servlet.ServletException;
import jakarta.servlet.ServletInputStream;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletRequestWrapper;
import jakarta.servlet.http.HttpServletResponse;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.util.HexFormat;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.filter.OncePerRequestFilter;

/**
 * Limits the unauthenticated auth endpoints (brute-force and enumeration defence): per caller address and endpoint, and for
 * sign-in also per account name, so spreading attempts over many addresses against one account is still slowed. The
 * caller address is the real one, read through the trusted proxies ({@link ClientAddress}); counts live in Redis when it
 * is available ({@link ResilientRateCounter}).
 */
public class RateLimitFilter extends OncePerRequestFilter {
    private static final int WINDOW_SECONDS = 60;
    private static final Set<String> LIMITED = Set.of("/api/v1/auth/login", "/api/v1/auth/refresh",
            "/api/v1/auth/forgot-password", "/api/v1/auth/reset-password");
    private static final int MAX_BODY = 8192;
    private static final Pattern EMAIL = Pattern.compile("\"email\"\\s*:\\s*\"([^\"]{1,320})\"");

    private final RateCounter counter;
    private final ClientAddress addresses;
    private final int maxPerAddress;
    private final int maxPerAccount;

    public RateLimitFilter(RateCounter counter, ClientAddress addresses, int maxPerAddress, int maxPerAccount) {
        this.counter = counter;
        this.addresses = addresses;
        this.maxPerAddress = maxPerAddress;
        this.maxPerAccount = maxPerAccount;
    }

    /** One server, socket address only, no per-account limit. */
    public RateLimitFilter(int maxPerMinute) {
        this(new MemoryRateCounter(), new ClientAddress(""), maxPerMinute, Integer.MAX_VALUE);
    }

    @Override
    protected boolean shouldNotFilter(HttpServletRequest req) {
        return !"POST".equals(req.getMethod()) || !LIMITED.contains(req.getRequestURI());
    }

    @Override
    protected void doFilterInternal(HttpServletRequest req, HttpServletResponse res, FilterChain chain)
            throws ServletException, IOException {
        String path = req.getRequestURI();
        if (counter.hit(path + "|" + addresses.resolve(req), WINDOW_SECONDS) > maxPerAddress) {
            tooMany(res);
            return;
        }
        HttpServletRequest next = req;
        if ("/api/v1/auth/login".equals(path) && maxPerAccount < Integer.MAX_VALUE && req.getContentLength() >= 0 && req.getContentLength() <= MAX_BODY) {
            byte[] body = req.getInputStream().readAllBytes();
            next = new CachedBody(req, body);
            Matcher m = EMAIL.matcher(new String(body, StandardCharsets.UTF_8));
            if (m.find() && counter.hit("login-account|" + digest(m.group(1).trim().toLowerCase()), WINDOW_SECONDS) > maxPerAccount) {
                tooMany(res);
                return;
            }
        }
        chain.doFilter(next, res);
    }

    private static void tooMany(HttpServletResponse res) throws IOException {
        res.setStatus(429);
        res.setHeader("Retry-After", String.valueOf(WINDOW_SECONDS));
        res.setContentType("application/json");
        res.getWriter().write("{\"success\":false,\"error\":{\"code\":\"RATE_LIMITED\",\"message\":\"Too many requests. Try again later.\"}}");
    }

    /** The account name is stored only as a hash, never as the email. */
    private static String digest(String s) {
        try {
            return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(s.getBytes(StandardCharsets.UTF_8)));
        } catch (java.security.NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    /** Hands the body that was read for counting on to the controller. */
    private static final class CachedBody extends HttpServletRequestWrapper {
        private final byte[] body;

        CachedBody(HttpServletRequest request, byte[] body) {
            super(request);
            this.body = body;
        }

        @Override
        public ServletInputStream getInputStream() {
            ByteArrayInputStream in = new ByteArrayInputStream(body);
            return new ServletInputStream() {
                @Override public boolean isFinished() { return in.available() == 0; }
                @Override public boolean isReady() { return true; }
                @Override public void setReadListener(ReadListener l) { /* blocking only */ }
                @Override public int read() { return in.read(); }
                @Override public int read(byte[] b, int off, int len) { return in.read(b, off, len); }
            };
        }

        @Override
        public java.io.BufferedReader getReader() {
            return new java.io.BufferedReader(new java.io.InputStreamReader(getInputStream(), StandardCharsets.UTF_8));
        }

        @Override
        public int getContentLength() { return body.length; }
    }
}

package rw.lexora.identity.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.util.ArrayList;
import java.util.List;

/**
 * Works out the real address of a caller. In production every request arrives through the web container (or a TLS proxy
 * in front of it), so the socket address is always the proxy's. X-Forwarded-For is believed only when the request comes
 * from a trusted proxy, and it is read from the right: the first address that is not a trusted proxy is the client. A
 * header forged by a caller outside the trusted proxies is ignored.
 */
public class ClientAddress {
    private record Cidr(byte[] network, int bits) {
        boolean contains(byte[] address) {
            if (address.length != network.length) return false;
            int full = bits / 8;
            for (int i = 0; i < full; i++) if (address[i] != network[i]) return false;
            int rest = bits % 8;
            if (rest == 0) return true;
            int mask = 0xFF << (8 - rest);
            return (address[full] & mask) == (network[full] & mask);
        }
    }

    private final List<Cidr> trusted = new ArrayList<>();

    /** @param trustedProxies comma-separated addresses or CIDR ranges, e.g. "10.0.0.0/8, 172.16.0.0/12"; blank trusts nobody */
    public ClientAddress(String trustedProxies) {
        if (trustedProxies == null) return;
        for (String part : trustedProxies.split(",")) {
            String p = part.trim();
            if (p.isEmpty()) continue;
            try {
                String[] bits = p.split("/");
                byte[] net = InetAddress.getByName(bits[0].trim()).getAddress();
                trusted.add(new Cidr(net, bits.length > 1 ? Integer.parseInt(bits[1].trim()) : net.length * 8));
            } catch (UnknownHostException | RuntimeException e) {
                throw new IllegalArgumentException("lexora.security.trusted-proxies has an entry that is not an address or range: " + p);
            }
        }
    }

    public String resolve(HttpServletRequest req) {
        String socket = req.getRemoteAddr();
        String header = req.getHeader("X-Forwarded-For");
        if (header == null || header.isBlank() || !isTrusted(socket)) return socket;
        String[] hops = header.split(",");
        for (int i = hops.length - 1; i >= 0; i--) {
            String hop = hops[i].trim();
            if (hop.isEmpty()) continue;
            if (!hop.matches("[0-9a-fA-F:.]+")) return socket; // not an address: do not believe the header at all
            if (!isTrusted(hop)) return hop;
        }
        return socket;
    }

    private boolean isTrusted(String address) {
        if (trusted.isEmpty() || address == null || !address.matches("[0-9a-fA-F:.]+")) return false; // never resolve a name from a header
        try {
            byte[] raw = InetAddress.getByName(address).getAddress();
            return trusted.stream().anyMatch(c -> c.contains(raw));
        } catch (UnknownHostException e) {
            return false;
        }
    }
}

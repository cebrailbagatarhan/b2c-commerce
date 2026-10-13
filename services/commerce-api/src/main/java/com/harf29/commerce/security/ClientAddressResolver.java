package com.harf29.commerce.security;

import jakarta.servlet.http.HttpServletRequest;
import java.net.InetAddress;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

/**
 * Resolves the client address used for rate limiting and audit hashing.
 * X-Forwarded-For is honored only when the direct peer is a trusted proxy;
 * otherwise a client could rotate the header to evade per-client limits.
 */
@Component
public class ClientAddressResolver {
    public static final String DEFAULT_TRUSTED_PROXIES =
        "127.0.0.0/8,::1/128,10.0.0.0/8,172.16.0.0/12,192.168.0.0/16,100.64.0.0/10,"
            + "169.254.0.0/16,fc00::/7,fe80::/10";

    private final List<Cidr> trusted;

    public ClientAddressResolver(
        @Value("${commerce.security.trusted-proxies:" + DEFAULT_TRUSTED_PROXIES + "}") String trustedProxies
    ) {
        this.trusted = parse(trustedProxies);
    }

    public String resolve(HttpServletRequest request) {
        String remote = request.getRemoteAddr();
        String peer = remote == null || remote.isBlank() ? "unknown" : remote;
        if (!isTrusted(peer)) return peer;

        String forwarded = request.getHeader("X-Forwarded-For");
        if (forwarded == null || forwarded.isBlank()) return peer;
        String[] parts = forwarded.split(",");
        // Walk from the right: the right-most entry not belonging to a trusted proxy is the client.
        for (int i = parts.length - 1; i >= 0; i--) {
            String candidate = parts[i].trim();
            if (!isLiteralIp(candidate)) return peer;
            if (!isTrusted(candidate)) return candidate;
        }
        String first = parts[0].trim();
        return isLiteralIp(first) ? first : peer;
    }

    boolean isTrusted(String address) {
        byte[] bytes = literalBytes(address);
        if (bytes == null) return false;
        for (Cidr cidr : trusted) {
            if (cidr.contains(bytes)) return true;
        }
        return false;
    }

    private static boolean isLiteralIp(String value) {
        return literalBytes(value) != null;
    }

    private static byte[] literalBytes(String value) {
        if (value == null || value.isEmpty() || value.length() > 45) return null;
        for (int i = 0; i < value.length(); i++) {
            char c = value.charAt(i);
            boolean ok = (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f') || (c >= 'A' && c <= 'F')
                || c == '.' || c == ':';
            if (!ok) return null; // never trigger DNS lookups for hostnames
        }
        try {
            return InetAddress.getByName(value).getAddress();
        } catch (Exception exception) {
            return null;
        }
    }

    private static List<Cidr> parse(String value) {
        List<Cidr> result = new ArrayList<>();
        if (value == null) return result;
        Arrays.stream(value.split(","))
            .map(String::trim)
            .filter(s -> !s.isEmpty())
            .forEach(entry -> {
                String[] pieces = entry.split("/", 2);
                byte[] base = literalBytes(pieces[0]);
                if (base == null) {
                    throw new IllegalArgumentException("Invalid trusted proxy entry: " + entry);
                }
                int bits = pieces.length == 2 ? Integer.parseInt(pieces[1].trim()) : base.length * 8;
                if (bits < 0 || bits > base.length * 8) {
                    throw new IllegalArgumentException("Invalid trusted proxy prefix: " + entry);
                }
                result.add(new Cidr(base, bits));
            });
        return result;
    }

    private record Cidr(byte[] base, int bits) {
        boolean contains(byte[] address) {
            if (address.length != base.length) return false;
            int full = bits / 8;
            for (int i = 0; i < full; i++) {
                if (address[i] != base[i]) return false;
            }
            int rest = bits % 8;
            if (rest == 0) return true;
            int mask = (0xFF << (8 - rest)) & 0xFF;
            return (address[full] & mask) == (base[full] & mask);
        }
    }
}

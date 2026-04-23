package com.echo.emitter.cache;

import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpMethod;

import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * Stable SHA-256 over method, path+query, body, and filtered request headers.
 */
public final class RequestSignature {

    private static final Set<String> HOP_BY_HOP = Set.of(
        "connection", "keep-alive", "proxy-authenticate", "proxy-authorization",
        "te", "trailers", "transfer-encoding", "upgrade", "host"
    );

    private RequestSignature() {
    }

    public static String hexDigest(
            HttpMethod method,
            String pathWithQuery,
            byte[] body,
            HttpHeaders headers,
            List<String> includeOnlyLowercase,
            List<String> extraExcludesLowercase
    ) {
        String canonical = canonicalString(method, pathWithQuery, body, headers, includeOnlyLowercase, extraExcludesLowercase);
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] hash = md.digest(canonical.getBytes(StandardCharsets.UTF_8));
            StringBuilder sb = new StringBuilder(hash.length * 2);
            for (byte b : hash) {
                sb.append(String.format(Locale.ROOT, "%02x", b));
            }
            return sb.toString();
        } catch (NoSuchAlgorithmException e) {
            throw new IllegalStateException(e);
        }
    }

    static String canonicalString(
            HttpMethod method,
            String pathWithQuery,
            byte[] body,
            HttpHeaders headers,
            List<String> includeOnlyLowercase,
            List<String> extraExcludesLowercase
    ) {
        StringBuilder sb = new StringBuilder();
        sb.append(method.name()).append('\n');
        sb.append(pathWithQuery).append('\n');
        sb.append(java.util.Base64.getEncoder().encodeToString(body != null ? body : new byte[0])).append('\n');

        TreeMap<String, List<String>> sorted = new TreeMap<>();
        headers.forEach((name, values) -> {
            if (name == null || values == null || values.isEmpty()) {
                return;
            }
            String lower = name.toLowerCase(Locale.ROOT);
            if (HOP_BY_HOP.contains(lower)) {
                return;
            }
            if (extraExcludesLowercase != null) {
                for (String ex : extraExcludesLowercase) {
                    if (ex != null && lower.equals(ex.toLowerCase(Locale.ROOT))) {
                        return;
                    }
                }
            }
            if (includeOnlyLowercase != null && !includeOnlyLowercase.isEmpty()) {
                boolean allowed = false;
                for (String inc : includeOnlyLowercase) {
                    if (inc != null && lower.equals(inc.toLowerCase(Locale.ROOT))) {
                        allowed = true;
                        break;
                    }
                }
                if (!allowed) {
                    return;
                }
            }
            sorted.put(lower, new ArrayList<>(values));
        });
        for (Map.Entry<String, List<String>> e : sorted.entrySet()) {
            e.getValue().sort(Comparator.naturalOrder());
            for (String v : e.getValue()) {
                sb.append(e.getKey()).append(':').append(v).append('\n');
            }
        }
        return sb.toString();
    }
}

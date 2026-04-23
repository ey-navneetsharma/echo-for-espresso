package com.echo.emitter.cache;

import org.springframework.http.HttpHeaders;

import java.util.List;
import java.util.Map;

/**
 * Serialized form stored under {@code captures/live-cache/*.json}.
 */
public record CachedExchange(
    String signatureHex,
    String method,
    String pathWithQuery,
    Map<String, List<String>> requestHeaders,
    String requestBodyBase64,
    int responseStatus,
    Map<String, List<String>> responseHeaders,
    String responseBodyBase64
) {
    public HttpHeaders responseHeadersAsHttpHeaders() {
        HttpHeaders h = new HttpHeaders();
        if (responseHeaders != null) {
            responseHeaders.forEach((name, values) -> {
                if (name != null && values != null) {
                    h.addAll(name, values);
                }
            });
        }
        return h;
    }

    public byte[] responseBodyBytes() {
        if (responseBodyBase64 == null || responseBodyBase64.isEmpty()) {
            return new byte[0];
        }
        return java.util.Base64.getDecoder().decode(responseBodyBase64);
    }
}
